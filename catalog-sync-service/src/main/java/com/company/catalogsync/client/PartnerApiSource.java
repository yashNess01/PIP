package com.company.catalogsync.client;

import com.company.catalogsync.model.PartnerConfig;

import java.nio.file.Path;

/** Pulls every page from a partner REST API into one local NDJSON file (one JSON object per line). */
public interface PartnerApiSource {

    Path downloadAll(PartnerConfig partner) throws Exception;

}
