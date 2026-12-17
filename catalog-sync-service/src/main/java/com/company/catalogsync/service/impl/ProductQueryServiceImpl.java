package com.company.catalogsync.service.impl;

import com.company.catalogsync.dto.request.ProductFilter;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.PriceChangeView;
import com.company.catalogsync.dto.response.ProductView;
import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.entity.PriceHistoryEntity;
import com.company.catalogsync.entity.ProductEntity;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.repository.PriceHistoryRepository;
import com.company.catalogsync.repository.ProductRepository;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.service.ProductQueryService;
import com.company.catalogsync.util.Paging;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Product search and detail. PARTNER callers only ever see their own partner's products. */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
@Slf4j
public class ProductQueryServiceImpl implements ProductQueryService {

    private static final Map<String, String> SORTABLE = Map.of("gtin", "gtin", "sku", "partnerSku", "name", "name",
            "brand", "brand", "category", "category", "price", "price", "updatedAt", "updatedAt");

    /** A price can change every day, so a page shows the last 20 changes. */
    private static final int PRICE_HISTORY_PAGE = 20;

    private final ProductRepository products;
    private final PriceHistoryRepository prices;
    private final PartnerRepository partners;
    private final SyncRunRepository runs;

    @Override
    public PageResult<ProductView> search(ProductFilter f, Integer page, Integer size, String sort, AccessScope scope) {
        log.debug("search: gtin={}, sku={}, partnerCode={}, brand={}, category={}, status={}, page={}, size={}",
                f.gtin(), f.sku(), f.partnerCode(), f.brand(), f.category(), f.status(), page, size);
        Long partnerId = scope.effectivePartner(f.partnerCode() == null ? null : partnerIdOrMissing(f.partnerCode()));
        Specification<ProductEntity> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (partnerId != null) {
                ps.add(cb.equal(root.get("partnerId"), partnerId));
            }
            if (f.gtin() != null) {
                String g = f.gtin().trim();
                ps.add(cb.equal(root.get("gtin"), g));
            }
            if (f.sku() != null) {
                ps.add(cb.equal(root.get("partnerSku"), f.sku().trim()));
            }
            if (f.brand() != null) {
                ps.add(cb.equal(root.get("brand"), f.brand().trim()));
            }
            if (f.category() != null) {
                ps.add(cb.equal(root.get("category"), f.category().trim().toUpperCase()));
            }
            ps.add(cb.equal(root.get("status"), f.status() == null ? ProductStatus.ACTIVE : f.status()));
            if (f.q() != null && !f.q().isBlank()) {
                String like = "%" + f.q().trim().toLowerCase().replace("%", "\\%").replace("_", "\\_") + "%";
                ps.add(cb.like(cb.lower(root.get("name")), like, '\\'));
            }
            return cb.and(ps.toArray(Predicate[]::new));
        };
        Page<ProductEntity> result = products.findAll(spec, Paging.of(page, size, sort, SORTABLE, Sort.by("id")));
        Map<Long, String> codes = partnerCodes(result.getContent().stream().map(ProductEntity::getPartnerId).toList());
        PageResult<ProductView> body = PageResult.of(result, p -> view(p, codes.get(p.getPartnerId())));
        log.debug("search: returned {} of {} products", body.content().size(), body.totalElements());
        return body;
    }

    @Override
    public ProductView get(String publicId, AccessScope scope) {
        log.debug("get: publicId={}", publicId);
        ProductEntity p = find(publicId, scope);
        ProductView result = view(p, partnerCodes(List.of(p.getPartnerId())).get(p.getPartnerId()));
        log.debug("get: publicId={} found", publicId);
        return result;
    }

    @Override
    public PageResult<PriceChangeView> priceHistory(String publicId, Integer page, Integer size, AccessScope scope) {
        log.debug("priceHistory: publicId={}, page={}, size={}", publicId, page, size);
        ProductEntity p = find(publicId, scope);
        Page<PriceHistoryEntity> history = prices.findByProductIdOrderByChangedAtDesc(p.getId(),
                Paging.of(page, size == null ? PRICE_HISTORY_PAGE : size, null, Map.of(), Sort.unsorted()));
        Map<Long, String> runIds = runs.findAllById(history.getContent().stream().map(PriceHistoryEntity::getRunId).toList())
                .stream().collect(Collectors.toMap(SyncRunEntity::getId, SyncRunEntity::getRunUuid));
        PageResult<PriceChangeView> result = PageResult.of(history, h -> new PriceChangeView(runIds.get(h.getRunId()), h.getOldMrp(), h.getNewMrp(),
                h.getOldPrice(), h.getNewPrice(), h.getChangedAt()));
        log.debug("priceHistory: publicId={}, returned {} of {} entries", publicId, result.content().size(), result.totalElements());
        return result;
    }

    private ProductEntity find(String publicId, AccessScope scope) {
        return products.findOne((root, q, cb) -> cb.equal(root.get("publicId"), publicId))
                .filter(p -> scope.canSee(p.getPartnerId()))
                .orElseThrow(() -> new NotFoundException("Product " + publicId + " not found"));
    }

    private Long partnerIdOrMissing(String code) {
        return partners.findByCode(code.trim().toUpperCase()).map(PartnerEntity::getId).orElse(-1L);
    }

    private Map<Long, String> partnerCodes(List<Long> ids) {
        Map<Long, String> m = new HashMap<>();
        partners.findAllById(ids.stream().distinct().toList()).forEach(p -> m.put(p.getId(), p.getCode()));
        return m;
    }

    private static ProductView view(ProductEntity p, String partnerCode) {
        return new ProductView(p.getPublicId(), partnerCode, p.getGtin(), p.getPartnerSku(), p.getName(), p.getBrand(),
                p.getCategory(), p.getDescription(), p.getMrp(), p.getPrice(), p.getCurrency(), p.getGstRate(), p.getHsnCode(),
                p.getUnitOfMeasure(), p.getNetQuantity(), p.getImageUrl(),
                p.getLaunchDate(), p.getDiscontinueDate(), p.getStatus().dbValue(), p.getInactiveReason(),
                p.getDeactivatedAt(), p.getCreatedAt(), p.getUpdatedAt());
    }
}
