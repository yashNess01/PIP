package com.company.catalogsync.integration.source;

import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.PartnerConfig;

import java.util.List;
import java.util.function.Consumer;

/**
 * Discovers new inbound files of a partner (shared folder or S3 prefix), claims each one so no other
 * instance takes it, and lands it in a local temp file.
 */
public interface InboundFileSource {

    SourceType sourceType();

    List<ClaimedFile> claimNew(PartnerConfig partner);

    /** What is waiting right now, without claiming or downloading anything: tells a caller what a trigger will do. */
    List<WaitingFile> peek(PartnerConfig partner);

    /** READY is taken by the next claim; the other states say why a file is left where it is. */
    enum FileState { READY, TOO_NEW, ALREADY_TAKEN, NOT_CSV }

    record WaitingFile(String name, FileState state) {
    }

    /**
     * @param input      the landed local copy
     * @param onComplete called with true on a processed outcome (move to processed/), false on failure (error/)
     * @param release    gives the claim back when the run could not start (partner busy)
     */
    record ClaimedFile(InputFile input, Consumer<Boolean> onComplete, Runnable release) {
    }
}
