package com.company.catalogsync.controller;

import com.company.catalogsync.dto.request.ProductFilter;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.PriceChangeView;
import com.company.catalogsync.dto.response.ProductView;
import com.company.catalogsync.enums.ProductStatus;
import com.company.catalogsync.security.CurrentUser;
import com.company.catalogsync.service.ProductQueryService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiPaths.V1 + "/products")
@Tag(name = "Products", description = "Search the catalog")
@PreAuthorize("hasAnyRole('VIEWER', 'PARTNER')")
@RequiredArgsConstructor
@Slf4j
public class ProductController {

    private final ProductQueryService products;

    @GetMapping
    @Operation(summary = "Search products", description = "Default status is ACTIVE. PARTNER callers see only their own products.")
    public PageResult<ProductView> search(
            @RequestParam(required = false) String gtin, @RequestParam(required = false) String sku,
            @RequestParam(required = false) String partner, @RequestParam(required = false) String brand,
            @RequestParam(required = false) String category, @RequestParam(required = false) ProductStatus status,
            @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size, @RequestParam(required = false) String sort) {
        log.debug("search: gtin={}, sku={}, partner={}, brand={}, category={}, status={}, q={}, page={}, size={}",
                gtin, sku, partner, brand, category, status, q, page, size);
        PageResult<ProductView> result = products.search(new ProductFilter(gtin, sku, partner, brand, category, status, q),
                page, size, sort, CurrentUser.scope());
        log.debug("search: returned {} of {} products", result.content().size(), result.totalElements());
        return result;
    }

    @GetMapping("/{id}")
    @Operation(summary = "Product detail")
    public ProductView get(@PathVariable String id) {
        log.debug("get: id={}", id);
        ProductView result = products.get(id, CurrentUser.scope());
        log.debug("get: id={} found", id);
        return result;
    }

    @GetMapping("/{id}/price-history")
    @Operation(summary = "MRP and price changes of one product, newest first, with run ids", description = "20 per page unless size is sent (at most 200)")
    public PageResult<PriceChangeView> priceHistory(@PathVariable String id, @RequestParam(required = false) Integer page,
                                                    @RequestParam(required = false) Integer size) {
        log.debug("priceHistory: id={}, page={}, size={}", id, page, size);
        PageResult<PriceChangeView> result = products.priceHistory(id, page, size, CurrentUser.scope());
        log.debug("priceHistory: id={}, returned {} of {} entries", id, result.content().size(), result.totalElements());
        return result;
    }
}
