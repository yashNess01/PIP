package com.company.catalogsync.ingestion;

import com.company.catalogsync.client.PartnerApiSource;
import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.exception.SourceRejectedException;
import com.company.catalogsync.exception.SourceUnavailableException;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.service.PromotionService;
import com.company.catalogsync.service.RunService;
import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.RunPolicies;
import com.company.catalogsync.util.TempFiles;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;

/**
 * The steps of the common ingestion flow. The Spring Integration flow (integration package) wires them
 * with channels, a filter, a router and an error channel; each step takes and returns the run context.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class IngestionPipeline {

    public static final String ERROR_INTERNAL = "INTERNAL_ERROR";
    public static final String ERROR_SOURCE_REJECTED = "SOURCE_REJECTED";

    private final PartnerApiSource partnerApi;
    private final ObjectStorage storage;
    private final FileGuard fileGuard;
    private final RecordStager stager;
    private final PromotionService promotion;
    private final RunService runService;

    /** Partner API runs have no file yet: page through the API into one NDJSON file. */
    public RunContext acquireInput(RunContext ctx) throws Exception {
        if (ctx.input() != null || ctx.isDecided()) {
            return ctx;
        }
        if (ctx.source() != SourceType.API) {
            throw new IllegalStateException("Run " + ctx.runUuid() + " has no input");
        }
        Path ndjson = partnerApi.downloadAll(ctx.partner());
        TempFiles.Landed landed;
        try (InputStream in = Files.newInputStream(ndjson)) {
            landed = TempFiles.land(in, Long.MAX_VALUE, InputFormat.NDJSON.extension());
        } finally {
            Files.deleteIfExists(ndjson);
        }
        String name = ctx.partner().code().toLowerCase() + "-api-" + LocalDate.now(ZoneOffset.UTC) + InputFormat.NDJSON.extension();
        ctx.input(new InputFile(landed.path(), name, landed.size(), landed.sha256(), InputFormat.NDJSON, Long.MAX_VALUE));
        runService.recordInput(ctx);
        return ctx;
    }

    public RunContext guard(RunContext ctx) throws IOException {
        return fileGuard.check(ctx);
    }

    /** Stores the untouched input at raw/{partner}/{yyyy}/{MM}/{dd}/{runId}_{file}. */
    public RunContext archive(RunContext ctx) throws IOException {
        if (ctx.rawLocation() == null) {
            LocalDate d = LocalDate.now(ZoneOffset.UTC);
            String key = "raw/%s/%04d/%02d/%02d/%s_%s".formatted(ctx.partner().code(), d.getYear(), d.getMonthValue(),
                    d.getDayOfMonth(), ctx.runUuid(), safeName(ctx.input().fileName(), ctx.input().format()));
            ctx.rawLocation(storage.put(key, ctx.input().path()));
            runService.recordInput(ctx);
        }
        return ctx;
    }

    public RunContext stage(RunContext ctx) throws IOException {
        return stager.stage(ctx);
    }

    /** Dry runs stop here: VALIDATED, report only, nothing promoted. */
    public RunContext markValidated(RunContext ctx) {
        ctx.rejectRatio(RunPolicies.rejectRatio(ctx.counts().rejected, ctx.counts().total));
        ctx.decide(RunStatus.VALIDATED, (String) null, null);
        return ctx;
    }

    /** Loads: reject threshold, deactivation guard, then promotion (or QUARANTINED). */
    public RunContext promote(RunContext ctx) {
        return promotion.promote(ctx);
    }

    public RunContext finish(RunContext ctx) {
        return runService.finish(ctx);
    }

    /** Error channel: classify the failure and end the run as FAILED with an alert. */
    public RunContext fail(RunContext ctx, Throwable error) {
        Throwable cause = rootCause(error);
        String code;
        if (cause instanceof SourceUnavailableException) {
            code = ReasonCode.F_SOURCE_UNAVAILABLE.code();
        } else if (cause instanceof SourceRejectedException) {
            code = ERROR_SOURCE_REJECTED;
        } else {
            code = ERROR_INTERNAL;
        }
        log.error("Run {} failed ({}): {}", ctx.runUuid(), code, cause.toString(), cause);
        return runService.fail(ctx, code, cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
    }

    private static Throwable rootCause(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null && c.getCause() != c
                && !(c instanceof SourceUnavailableException)
                && !(c instanceof SourceRejectedException)) {
            c = c.getCause();
        }
        return c;
    }

    static String safeName(String fileName, InputFormat format) {
        String base = fileName == null ? "input" : Path.of(fileName).getFileName().toString();
        base = base.replaceAll("[^A-Za-z0-9._-]", "_");
        if (base.length() > 120) {
            base = base.substring(base.length() - 120);
        }
        return base.endsWith(format.extension()) ? base : base + format.extension();
    }
}
