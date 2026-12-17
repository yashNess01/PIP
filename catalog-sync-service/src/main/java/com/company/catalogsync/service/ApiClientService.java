package com.company.catalogsync.service;

import com.company.catalogsync.dto.request.ApiClientCreate;
import com.company.catalogsync.dto.response.ApiClientCreated;
import com.company.catalogsync.dto.response.ApiClientView;
import com.company.catalogsync.model.AccessScope;

import java.util.List;

/** See {@link ApiClientServiceImpl} for the implementation. */
public interface ApiClientService {

    ApiClientCreated create(ApiClientCreate c, AccessScope by);

    /**
     * Issues a new key. The previous key keeps working for the rotation grace period
     * (catalog-sync.retention.rotated-key-grace, default 7 days) and is then refused automatically.
     */
    ApiClientCreated rotate(String clientId, AccessScope by);

    void revoke(String clientId, AccessScope by);

    List<ApiClientView> list();

    /** Clears previous keys whose rotation grace has ended; returns how many. */
    int clearExpiredPreviousKeys();
}
