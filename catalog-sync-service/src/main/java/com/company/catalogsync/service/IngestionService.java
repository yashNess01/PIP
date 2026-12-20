package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.UploadCommand;
import com.company.catalogsync.dto.response.IngestionAccepted;
import com.company.catalogsync.dto.response.TriggerResult;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.model.AccessScope;

/** See {@link IngestionServiceImpl} for the implementation. */
public interface IngestionService {

    IngestionAccepted upload(UploadCommand cmd);

    /** POST /runs: runs the partner's configured pull source now. trigger: MANUAL, or SCHEDULED for a schedule outside the application. */
    TriggerResult trigger(String partnerCode, TriggerType trigger, AccessScope scope);

    /** POST /runs/{id}/retry: re-runs a FAILED run from its archived input (or re-pulls the API). */
    IngestionAccepted retry(String runUuid, AccessScope scope);

    IngestionAccepted retry(SyncRunEntity failed, TriggerType trigger, String by);
}
