package com.company.catalogsync.service;

import com.company.catalogsync.dto.response.DeactivationView;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.UploadReport;
import com.company.catalogsync.model.AccessScope;

/** See {@link UploadReportServiceImpl} for the implementation. */
public interface UploadReportService {

    /** The result of a run as the uploader should see it: rows to correct and products that would be switched off. */
    UploadReport report(String runUuid, AccessScope scope);

    /** Every live product that a waiting (or dry) run would switch off. */
    PageResult<DeactivationView> deactivations(String runUuid, Integer page, Integer size, AccessScope scope);
}
