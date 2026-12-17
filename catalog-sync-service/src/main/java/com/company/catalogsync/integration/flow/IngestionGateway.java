package com.company.catalogsync.integration.flow;

import com.company.catalogsync.model.RunContext;

import org.springframework.integration.annotation.Gateway;
import org.springframework.integration.annotation.MessagingGateway;

/**
 * Messaging gateway that implements the application's {@link IngestionFlow}: a call sends the run to
 * {@code ingestChannel} and blocks until the flow replies with the finalised run. Errors go to
 * {@code ingestErrorChannel}, which marks the run FAILED and replies, so callers always get a run back.
 */
@MessagingGateway(name = "ingestionGateway", errorChannel = IngestionFlowConfig.ERROR_CHANNEL)
public interface IngestionGateway extends IngestionFlow {

    @Override
    @Gateway(requestChannel = IngestionFlowConfig.INGEST_CHANNEL)
    RunContext process(RunContext ctx);
}
