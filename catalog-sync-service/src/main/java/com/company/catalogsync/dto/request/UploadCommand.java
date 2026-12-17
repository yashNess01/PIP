package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.UploadMode;
import com.company.catalogsync.model.AccessScope;

import java.io.InputStream;

public record UploadCommand(String partnerCode, String fileName, InputStream content, UploadMode mode,
                            String resubmitOf, String idempotencyKey, AccessScope scope) {
}
