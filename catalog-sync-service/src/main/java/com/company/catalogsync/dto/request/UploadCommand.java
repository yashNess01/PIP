package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.UploadMode;
import com.company.catalogsync.model.AccessScope;

import java.io.InputStream;

/**
 * respondAsync: answer with the run id at once, do not wait for the result (header "Prefer: respond-async").
 * scheduled: sent by a schedule outside the application (header "X-Trigger-Type: SCHEDULED").
 */
public record UploadCommand(String partnerCode, String fileName, InputStream content, UploadMode mode,
                            String resubmitOf, String idempotencyKey, AccessScope scope,
                            boolean respondAsync, boolean scheduled) {
}
