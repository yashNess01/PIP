package com.company.catalogsync.model;

import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.lock.PartnerLock;

import lombok.RequiredArgsConstructor;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The message payload that travels through the ingestion flow. It carries the run's identity,
 * its input and the outcome decided by the steps. One instance belongs to one run and one thread.
 */
@RequiredArgsConstructor
public final class RunContext {

    private final long runId;
    private final String runUuid;
    private final PartnerConfig partner;
    private final RunMode mode;
    private final TriggerType trigger;
    private final SourceType source;
    private final Long parentRunId;
    private final String correlationId;
    private final List<Consumer<Boolean>> completionCallbacks = new ArrayList<>();
    private PartnerLock.RunLock lock;
    private InputFile input;
    private String rawLocation;

    private RunStatus outcome;
    private String errorCode;
    private String decidedBy;
    private String errorMessage;
    private Long duplicateOfRunId;
    private boolean approval;
    private final RunCounts counts = new RunCounts();
    private BigDecimal rejectRatio;

    public long runId() { return runId; }
    public String runUuid() { return runUuid; }
    public PartnerConfig partner() { return partner; }
    public RunMode mode() { return mode; }
    public TriggerType trigger() { return trigger; }
    public SourceType source() { return source; }
    public Long parentRunId() { return parentRunId; }
    public String correlationId() { return correlationId; }
    public PartnerLock.RunLock lock() { return lock; }
    public void lock(PartnerLock.RunLock lock) { this.lock = lock; }
    public InputFile input() { return input; }
    public void input(InputFile input) { this.input = input; }
    public String rawLocation() { return rawLocation; }
    public void rawLocation(String rawLocation) { this.rawLocation = rawLocation; }
    public RunStatus outcome() { return outcome; }
    public String errorCode() { return errorCode; }
    public String decidedBy() { return decidedBy; }
    public void decidedBy(String who) { this.decidedBy = who; }
    public String errorMessage() { return errorMessage; }
    public Long duplicateOfRunId() { return duplicateOfRunId; }
    public void duplicateOfRunId(Long id) { this.duplicateOfRunId = id; }
    public RunCounts counts() { return counts; }
    public BigDecimal rejectRatio() { return rejectRatio; }
    public void rejectRatio(BigDecimal ratio) { this.rejectRatio = ratio; }
    public boolean isApproval() { return approval; }
    public void approval(boolean approval) { this.approval = approval; }

    public boolean isDryRun() {
        return mode == RunMode.VALIDATE_ONLY;
    }

    public boolean isResubmit() {
        return trigger == TriggerType.RESUBMIT;
    }

    /** True once a step has decided the final (or quarantined) status. */
    public boolean isDecided() {
        return outcome != null;
    }

    public void decide(RunStatus status, ReasonCode code, String message) {
        decide(status, code == null ? null : code.code(), message);
    }

    public void decide(RunStatus status, String code, String message) {
        this.outcome = status;
        this.errorCode = code;
        this.errorMessage = message;
    }

    /** Called after the run is finalised with true on a processed outcome, false on failure. */
    public void onCompletion(Consumer<Boolean> callback) {
        completionCallbacks.add(callback);
    }

    public List<Consumer<Boolean>> completionCallbacks() {
        return List.copyOf(completionCallbacks);
    }
}
