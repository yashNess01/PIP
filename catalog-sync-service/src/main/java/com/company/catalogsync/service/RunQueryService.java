package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.RunFilter;
import com.company.catalogsync.dto.response.PageResult;
import com.company.catalogsync.dto.response.RunDetail;
import com.company.catalogsync.dto.response.RunSummary;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.model.AccessScope;

/** See {@link RunQueryServiceImpl} for the implementation. */
public interface RunQueryService {

    PageResult<RunSummary> list(RunFilter f, Integer page, Integer size, String sort, AccessScope scope);

    RunDetail get(String runUuid, AccessScope scope);

    /** The run if it exists and the caller may see it; otherwise 404 (never 403, so nothing leaks). */
    SyncRunEntity find(String runUuid, AccessScope scope);
}
