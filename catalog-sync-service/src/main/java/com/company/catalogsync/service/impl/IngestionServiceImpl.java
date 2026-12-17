package com.company.catalogsync.service.impl;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.dto.request.UploadCommand;
import com.company.catalogsync.dto.response.IngestionAccepted;
import com.company.catalogsync.dto.response.TriggerResult;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.enums.UploadMode;
import com.company.catalogsync.exception.BusinessException;
import com.company.catalogsync.exception.NotFoundException;
import com.company.catalogsync.exception.RunInProgressException;
import com.company.catalogsync.exception.SourceUnavailableException;
import com.company.catalogsync.ingestion.RunExecutor;
import com.company.catalogsync.ingestion.ScheduledSources;
import com.company.catalogsync.integration.flow.IngestionFlow;
import com.company.catalogsync.integration.source.InboundFileSource.FileState;
import com.company.catalogsync.integration.source.InboundFileSource.WaitingFile;
import com.company.catalogsync.model.AccessScope;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.model.RunOpenRequest;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RunJdbcRepository;
import com.company.catalogsync.service.IngestionService;
import com.company.catalogsync.service.PartnerConfigService;
import com.company.catalogsync.service.RunService;
import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.TempFiles;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Future;

/** On-demand use cases: upload, dry run, resubmit, manual trigger and retry. */
@Service
@RequiredArgsConstructor
@Slf4j
public class IngestionServiceImpl implements IngestionService {

    private final PartnerConfigService partners;
    private final RunService runService;
    private final IngestionFlow flow;
    private final RunExecutor executor;
    private final SyncRunRepository runs;
    private final RunJdbcRepository runJdbc;
    private final ObjectStorage storage;
    private final ScheduledSources scheduledSources;
    private final CatalogSyncProperties props;

    @Override
    public IngestionAccepted upload(UploadCommand cmd) {
        log.debug("upload: partnerCode={}, mode={}, fileName={}", cmd.partnerCode(), cmd.mode(), cmd.fileName());
        PartnerConfig partner = partnerFor(cmd.partnerCode(), cmd.scope());
        if (cmd.idempotencyKey() != null && cmd.mode() != UploadMode.VALIDATE) {
            Optional<SyncRunEntity> earlier = runs.findByPartnerIdAndIdempotencyKey(partner.id(), cmd.idempotencyKey());
            if (earlier.isPresent()) {
                log.debug("upload: idempotent replay, runId={}", earlier.get().getRunUuid());
                return new IngestionAccepted(earlier.get().getRunUuid(), earlier.get().getStatus(), partner,
                        earlier.get().getFileName(), true);
            }
        }
        long max = props.limits().uploadMax().toBytes();
        TempFiles.Landed landed;
        try {
            landed = TempFiles.land(cmd.content(), max, InputFormat.CSV.extension());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (landed.tooLarge()) {
            deleteQuietly(landed);
            throw new BusinessException(413, "FILE_TOO_LARGE", "Uploads are limited to " + props.limits().uploadMax()
                    + " (" + ReasonCode.F_SIZE.code() + ")");
        }
        InputFile input = new InputFile(landed.path(), cmd.fileName(), landed.size(), landed.sha256(), InputFormat.CSV, max);

        if (cmd.mode() == UploadMode.VALIDATE) {
            RunContext ctx = runService.open(new RunOpenRequest(partner, RunMode.VALIDATE_ONLY, TriggerType.UPLOAD,
                    SourceType.UPLOAD, cmd.scope().principal(), input, null, 1, null));
            RunContext done = flow.process(ctx);
            String warning = null;
            if (done.duplicateOfRunId() != null) {
                warning = "This file content was already loaded by run "
                        + runs.findById(done.duplicateOfRunId()).map(SyncRunEntity::getRunUuid).orElse("?");
            }
            log.debug("upload: dry run complete, runId={}, outcome={}", done.runUuid(), done.outcome());
            return new IngestionAccepted(done.runUuid(), done.outcome(), partner, cmd.fileName(), false, warning);
        }

        Long parentId = null;
        String parentProblem = null;
        TriggerType trigger = TriggerType.UPLOAD;
        if (cmd.mode() == UploadMode.RESUBMIT) {
            trigger = TriggerType.RESUBMIT;
            Optional<SyncRunEntity> parent = runs.findByRunUuid(cmd.resubmitOf() == null ? "" : cmd.resubmitOf());
            if (parent.isEmpty() || !parent.get().getPartnerId().equals(partner.id())) {
                parentProblem = "Run " + cmd.resubmitOf() + " does not exist for partner " + partner.code();
            } else if (parent.get().getRunMode() != RunMode.LOAD || !parent.get().getStatus().isLoaded()) {
                parentProblem = "Run " + cmd.resubmitOf() + " is not a loaded run (status " + parent.get().getStatus() + ")";
            } else {
                parentId = parent.get().getId();
            }
        }

        RunContext ctx;
        try {
            ctx = runService.open(new RunOpenRequest(partner, RunMode.LOAD, trigger, SourceType.UPLOAD,
                    cmd.scope().principal(), input, parentId, 1, cmd.idempotencyKey()));
        } catch (RuntimeException e) {
            deleteQuietly(landed);
            throw e;
        }
        if (parentProblem != null) {
            ctx.decide(RunStatus.REJECTED_FILE, ReasonCode.F_RESUBMIT_PARENT, parentProblem);
            runService.finish(ctx);
            log.info("upload: resubmit rejected, runId={}, reason={}", ctx.runUuid(), parentProblem);
            return new IngestionAccepted(ctx.runUuid(), RunStatus.REJECTED_FILE, partner, cmd.fileName(), false);
        }
        Optional<Long> duplicateOf = runJdbc.findIngestedRun(partner.id(), landed.sha256());
        if (duplicateOf.isPresent()) {
            String originalRun = runs.findById(duplicateOf.get()).map(SyncRunEntity::getRunUuid).orElse(null);
            ctx.decide(RunStatus.SKIPPED_DUPLICATE, ReasonCode.F_DUPLICATE,
                    "Same file content was already processed by run " + originalRun);
            runService.finish(ctx);
            log.info("upload: duplicate file for partnerCode={}, originalRunId={}", cmd.partnerCode(), originalRun);
            throw new BusinessException(409, "DUPLICATE_FILE", "This file was already processed for partner " + partner.code(),
                    Map.of("originalRunId", String.valueOf(originalRun), "runId", ctx.runUuid()));
        }
        Future<?> task = executor.submit(ctx);
        log.debug("upload: runId={} submitted", ctx.runUuid());
        RunStatus status = RunStatus.IN_PROGRESS;
        if (props.uploads().syncResponse()) {
            if (executor.await(task, props.uploads().syncTimeout()) && ctx.outcome() != null) {
                status = ctx.outcome();
            } else {
                log.info("upload: runId={} not finished after {}, answering 202", ctx.runUuid(), props.uploads().syncTimeout());
            }
        }
        return new IngestionAccepted(ctx.runUuid(), status, partner, cmd.fileName(), false);
    }

    /** POST /runs: runs the partner's configured pull source now. */
    @Override
    public TriggerResult trigger(String partnerCode, AccessScope scope) {
        log.debug("trigger: partnerCode={}", partnerCode);
        PartnerConfig partner = partnerFor(partnerCode, scope);
        if (partner.sourceType() == SourceType.UPLOAD) {
            throw new BusinessException(422, "NO_PULL_SOURCE", "Partner " + partner.code() + " only sends uploads");
        }
        if (partner.sourceType() == SourceType.API) {
            RunContext ctx = runService.open(new RunOpenRequest(partner, RunMode.LOAD, TriggerType.MANUAL,
                    SourceType.API, scope.principal(), null, null, 1, null));
            executor.submit(ctx);
            log.info("trigger: partnerCode={}, runId={} submitted (API source)", partnerCode, ctx.runUuid());
            return new TriggerResult(partner.code(), TriggerResult.IN_PROGRESS, "Reading the partner API", ctx.runUuid(), null, null);
        }
        // S3 / folder: fail fast with 409 when busy, then process new files in the background.
        runService.activeRunId(partner.id()).ifPresent(active -> {
            throw new RunInProgressException(partner.code(), active);
        });
        List<WaitingFile> waiting;
        try {
            waiting = scheduledSources.peek(partner);
        } catch (SourceUnavailableException e) {
            log.warn("trigger: source of {} unavailable: {}", partnerCode, e.getMessage());
            throw new BusinessException(503, "SOURCE_UNAVAILABLE", "The files of " + partner.code() + " cannot be read right now; try again later");
        }
        List<String> ready = waiting.stream().filter(f -> f.state() == FileState.READY).map(WaitingFile::name).toList();
        List<TriggerResult.SkippedFile> skipped = waiting.stream().filter(f -> f.state() != FileState.READY)
                .map(f -> new TriggerResult.SkippedFile(f.name(), skipReason(f.state()))).toList();
        if (ready.isEmpty()) {
            log.info("trigger: partnerCode={} has no new files, {} skipped", partnerCode, skipped.size());
            String message = skipped.isEmpty()
                    ? "The folder of " + partner.code() + " is empty; add a .csv file and trigger again"
                    : "No new files for " + partner.code() + ": " + skipped.size() + " in the folder, none can be loaded (see skipped)";
            return new TriggerResult(partner.code(), TriggerResult.NO_FILES, message, null, ready, skipped);
        }
        executor.submit("trigger-" + partner.code(),
                () -> scheduledSources.runPartner(partner, TriggerType.MANUAL, scope.principal()), () -> { });
        log.info("trigger: partnerCode={} submitted, {} files", partnerCode, ready.size());
        return new TriggerResult(partner.code(), TriggerResult.IN_PROGRESS,
                ready.size() + (ready.size() == 1 ? " file" : " files") + " found, processing started", null, ready, skipped);
    }

    private String skipReason(FileState state) {
        return switch (state) {
            case TOO_NEW -> "Copied or changed less than " + props.folder().stableFor().toSeconds() + " seconds ago; trigger again shortly";
            case ALREADY_TAKEN -> "Already picked up before and not changed since";
            case NOT_CSV -> "Only .csv files are read";
            case READY -> "";
        };
    }

    /** POST /runs/{id}/retry: re-runs a FAILED run from its archived input (or re-pulls the API). */
    @Override
    public IngestionAccepted retry(String runUuid, AccessScope scope) {
        log.debug("retry: runUuid={}", runUuid);
        SyncRunEntity failed = runs.findByRunUuid(runUuid).filter(r -> scope.canSee(r.getPartnerId()))
                .orElseThrow(() -> new NotFoundException("Run " + runUuid + " not found"));
        return retry(failed, TriggerType.RETRY, scope.principal());
    }

    @Override
    public IngestionAccepted retry(SyncRunEntity failed, TriggerType trigger, String by) {
        log.debug("retry: runUuid={}, trigger={}", failed.getRunUuid(), trigger);
        if (failed.getStatus() != RunStatus.FAILED) {
            throw new BusinessException(409, "RUN_NOT_FAILED", "Only FAILED runs can be retried; this run is " + failed.getStatus());
        }
        PartnerConfig partner = partners.byId(failed.getPartnerId());
        InputFile input = null;
        if (failed.getRawLocation() != null) {
            InputFormat format = InputFormat.fromLocation(failed.getRawLocation());
            try (InputStream in = storage.open(failed.getRawLocation())) {
                TempFiles.Landed landed = TempFiles.land(in, Long.MAX_VALUE, format.extension());
                long max = failed.getSourceType() == SourceType.UPLOAD ? props.limits().uploadMax().toBytes()
                        : props.limits().fileMax().toBytes();
                input = new InputFile(landed.path(), failed.getFileName(), landed.size(), landed.sha256(), format,
                        format == InputFormat.NDJSON ? Long.MAX_VALUE : max);
            } catch (IOException e) {
                throw new BusinessException(409, "RAW_INPUT_UNAVAILABLE", "The archived input of run " + failed.getRunUuid()
                        + " cannot be read: " + e.getMessage());
            }
        } else if (failed.getSourceType() != SourceType.API) {
            throw new BusinessException(409, "RAW_INPUT_UNAVAILABLE", "Run " + failed.getRunUuid() + " has no archived input");
        }
        RunContext ctx = runService.open(new RunOpenRequest(partner, failed.getRunMode(), trigger,
                failed.getSourceType(), by, input, failed.getId(), failed.getAttempt() + 1, null));
        ctx.rawLocation(failed.getRawLocation());
        executor.submit(ctx);
        log.info("retry: runUuid={}, newRunId={} submitted", failed.getRunUuid(), ctx.runUuid());
        return new IngestionAccepted(ctx.runUuid(), RunStatus.IN_PROGRESS, partner, failed.getFileName(), false);
    }

    private PartnerConfig partnerFor(String partnerCode, AccessScope scope) {
        PartnerConfig partner = partners.byCode(partnerCode);
        if (!scope.canSee(partner.id())) {
            throw new NotFoundException("Partner " + partnerCode + " not found");
        }
        return partner;
    }

    private static void deleteQuietly(TempFiles.Landed landed) {
        try {
            java.nio.file.Files.deleteIfExists(landed.path());
        } catch (IOException ignored) {
            // temp file; the OS cleans it up
        }
    }
}
