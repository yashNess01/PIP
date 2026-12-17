package com.company.catalogsync.service;

import com.company.catalogsync.dto.response.TokenResponse;

/** See {@link com.company.catalogsync.service.impl.AuthTokenServiceImpl} for the implementation. */
public interface AuthTokenService {

    /** Trades a valid API key for a signed JWT carrying the client's role (and partner_code for PARTNER). */
    TokenResponse issue(String apiKey);
}
