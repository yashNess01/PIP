package com.company.catalogsync.service.impl;

import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.service.PartnerConfigService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Loads partner configuration. */
@Component
@RequiredArgsConstructor
@Slf4j
public class PartnerConfigServiceImpl implements PartnerConfigService {

    private final PartnerRepository partners;

    @Override
    public PartnerConfig byCode(String code) {
        log.debug("byCode: code={}", code);
        PartnerConfig result = partners.findByCode(code == null ? "" : code.trim().toUpperCase())
                .map(this::toConfig)
                .orElseThrow(() -> new NotFoundException("Partner " + code + " not found"));
        log.debug("byCode: code={} found", code);
        return result;
    }

    @Override
    public PartnerConfig byId(Long id) {
        log.debug("byId: id={}", id);
        PartnerConfig result = partners.findById(id).map(this::toConfig)
                .orElseThrow(() -> new NotFoundException("Partner " + id + " not found"));
        log.debug("byId: id={} found", id);
        return result;
    }

    @Override
    public PartnerConfig toConfig(PartnerEntity p) {
        log.debug("toConfig: code={}", p.getCode());
        PartnerConfig result = new PartnerConfig(p.getId(), p.getCode(), p.getName(), p.getFeedType(), p.getSourceType(),
                p.getApiBaseUrl(), p.getApiPagination(), p.getApiPageSize(),
                p.getApiAuthType(), p.getApiSecretRef(), p.getRejectThresholdPct(), p.getDeactivationGuardPct(),
                p.getSummaryMode(), p.isEnabled());
        log.debug("toConfig: code={} built", p.getCode());
        return result;
    }

}
