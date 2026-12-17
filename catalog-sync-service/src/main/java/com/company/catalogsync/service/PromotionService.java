package com.company.catalogsync.service;

import com.company.catalogsync.model.RunContext;

/** See {@link PromotionServiceImpl} for the implementation. */
public interface PromotionService {

    /** Decides QUARANTINED or REJECTED_FILE, or promotes and decides SUCCEEDED / COMPLETED_WITH_REJECTS. */
    RunContext promote(RunContext ctx);
}
