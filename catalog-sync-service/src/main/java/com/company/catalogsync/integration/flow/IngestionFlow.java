package com.company.catalogsync.integration.flow;

import com.company.catalogsync.model.RunContext;

/**
 * Entry point of the common Spring Integration flow. Every channel (upload, S3, folder, partner API,
 * manual trigger, retry, resubmit, dry run) sends its opened run here. Returns when the run is finalised.
 */
public interface IngestionFlow {

    RunContext process(RunContext ctx);
}
