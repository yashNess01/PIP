package com.company.catalogsync.service;

import com.company.catalogsync.model.AccessScope;

/** See {@link QuarantineServiceImpl} for the implementation. */
public interface QuarantineService {

    /** Takes the partner lock and promotes the staged rows in the background. */
    String approve(String runUuid, AccessScope scope);

    String discard(String runUuid, AccessScope scope);

    /** The uploader accepts that products are switched off: loads the file (waits for the result when uploads.sync-response is on). */
    String confirm(String runUuid, AccessScope scope);

    /** The uploader withdraws a waiting upload; nothing is loaded and the file can be sent again. */
    String cancel(String runUuid, AccessScope scope);
}
