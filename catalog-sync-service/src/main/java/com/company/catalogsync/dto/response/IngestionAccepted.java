package com.company.catalogsync.dto.response;

import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.model.PartnerConfig;

/** Outcome of an accepted request: the run and whether it is still running (202) or already final. */
public record IngestionAccepted(String runId, RunStatus status, PartnerConfig partner, String fileName, boolean existing,
                       String warning) {
    public IngestionAccepted(String runId, RunStatus status, PartnerConfig partner, String fileName, boolean existing) {
        this(runId, status, partner, fileName, existing, null);
    }
}
