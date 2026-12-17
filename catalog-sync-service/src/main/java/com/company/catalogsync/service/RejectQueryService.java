package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.RejectSearch;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.RejectView;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.model.AccessScope;

import java.io.IOException;
import java.io.OutputStream;

/** See {@link RejectQueryServiceImpl} for the implementation. */
public interface RejectQueryService {

    PageResult<RejectView> forRun(String runUuid, String reasonCode, Resolution resolution, Integer page, Integer size, String sort, AccessScope scope);

    /** "Why wasn't my product updated?": rejects across runs by partner, GTIN, SKU, reason and time. */
    PageResult<RejectView> search(RejectSearch f, Integer page, Integer size, String sort, AccessScope scope);

    /**
     * Streams the rejected-rows file of a run: row_number, reject_ref, every template column as received,
     * error_description, how_to_fix (one line per rejected row). Open rejects only unless includeResolved.
     */
    void exportCsv(String runUuid, boolean includeResolved, AccessScope scope, OutputStream out) throws IOException;

    /** Streams the archived original input. */
    void downloadFile(String runUuid, AccessScope scope, OutputStream out) throws IOException;

    String fileName(String runUuid, AccessScope scope);
}
