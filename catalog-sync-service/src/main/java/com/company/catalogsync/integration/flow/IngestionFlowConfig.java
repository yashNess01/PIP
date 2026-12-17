package com.company.catalogsync.integration.flow;

import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.ingestion.IngestionPipeline;
import com.company.catalogsync.model.RunContext;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.annotation.IntegrationComponentScan;
import org.springframework.integration.dsl.IntegrationFlow;
import org.springframework.messaging.MessagingException;

/**
 * The common Spring Integration flow. Every channel adapter opens its run and sends it to the
 * {@link IngestionFlow} gateway; from there all inputs follow the same path:
 *
 * <pre>
 * ingestChannel -> enrich headers -> acquire input (API pages) -> file guard
 *   -> filter: decided? ----------------------------------------------> finalizeChannel
 *   -> archive raw -> parse, map, validate, stage / reject (chunked)
 *   -> complete (dry run: VALIDATED | threshold, guard, promotion) -> finalizeChannel
 * finalizeChannel -> finish run (status, counts, outbox, unlock) -> reply
 * any exception -> ingestErrorChannel -> FAILED + alert -> reply
 * </pre>
 */
@Configuration
@IntegrationComponentScan(basePackageClasses = IngestionGateway.class)
public class IngestionFlowConfig {

    public static final String INGEST_CHANNEL = "ingestChannel";
    public static final String FINALIZE_CHANNEL = "finalizeChannel";
    public static final String ERROR_CHANNEL = "ingestErrorChannel";

    @Bean
    public IntegrationFlow ingestionFlow(IngestionPipeline pipeline) {
        return IntegrationFlow.from(INGEST_CHANNEL)
                .enrichHeaders(h -> h
                        .headerFunction("runId", m -> ((RunContext) m.getPayload()).runUuid())
                        .headerFunction("partnerCode", m -> ((RunContext) m.getPayload()).partner().code())
                        .headerFunction("sourceType", m -> ((RunContext) m.getPayload()).source().dbValue())
                        .headerFunction("triggerType", m -> ((RunContext) m.getPayload()).trigger().dbValue())
                        .headerFunction("correlationId", m -> ((RunContext) m.getPayload()).correlationId()))
                .handle(RunContext.class, (ctx, headers) -> {
                    MDC.put("runId", ctx.runUuid());
                    MDC.put("partnerCode", ctx.partner().code());
                    MDC.put("correlationId", ctx.correlationId());
                    return Steps.call(() -> pipeline.acquireInput(ctx));
                })
                .handle(RunContext.class, (ctx, headers) -> Steps.call(() -> pipeline.guard(ctx)))
                .filter(RunContext.class, ctx -> !ctx.isDecided(), f -> f.discardChannel(FINALIZE_CHANNEL))
                .handle(RunContext.class, (ctx, headers) -> Steps.call(() -> pipeline.archive(ctx)))
                .handle(RunContext.class, (ctx, headers) -> Steps.call(() -> pipeline.stage(ctx)))
                .<RunContext, RunMode>route(RunContext::mode, r -> r
                        .subFlowMapping(RunMode.VALIDATE_ONLY, sf -> sf
                                .handle(RunContext.class, (ctx, h) -> pipeline.markValidated(ctx))
                                .channel(FINALIZE_CHANNEL))
                        .subFlowMapping(RunMode.LOAD, sf -> sf
                                .handle(RunContext.class, (ctx, h) -> pipeline.promote(ctx))
                                .channel(FINALIZE_CHANNEL)))
                .get();
    }

    @Bean
    public IntegrationFlow finalizeFlow(IngestionPipeline pipeline) {
        return IntegrationFlow.from(FINALIZE_CHANNEL)
                .handle(RunContext.class, (ctx, headers) -> {
                    try {
                        return pipeline.finish(ctx);
                    } finally {
                        MDC.clear();
                    }
                })
                .get();
    }

    @Bean
    public IntegrationFlow ingestErrorFlow(IngestionPipeline pipeline) {
        return IntegrationFlow.from(ERROR_CHANNEL)
                .handle(MessagingException.class, (ex, headers) -> {
                    try {
                        RunContext ctx = (RunContext) ex.getFailedMessage().getPayload();
                        return pipeline.fail(ctx, ex);
                    } finally {
                        MDC.clear();
                    }
                })
                .get();
    }

    /** Lets flow steps throw checked exceptions; the error channel classifies them. */
    static final class Steps {
        interface Step {
            RunContext run() throws Exception;
        }

        static RunContext call(Step step) {
            try {
                return step.run();
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new StepException(e);
            }
        }
    }

    static final class StepException extends RuntimeException {
        StepException(Throwable cause) {
            super(cause.getMessage(), cause);
        }
    }
}
