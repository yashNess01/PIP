package com.company.catalogsync.service;

import com.company.catalogsync.entity.PartnerEntity;
import com.company.catalogsync.model.PartnerConfig;

/** See {@link PartnerConfigServiceImpl} for the implementation. */
public interface PartnerConfigService {

    PartnerConfig byCode(String code);

    PartnerConfig byId(Long id);

    PartnerConfig toConfig(PartnerEntity p);
}
