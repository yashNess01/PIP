package com.company.catalogsync.dto.response;

import java.util.List;

/**
 * Answer of a manual trigger. files are being processed in the background, one run each; skipped are in the folder but
 * were not taken. runId is set for a partner API only: a folder can hold many files.
 */
public record TriggerResult(String partnerCode, String status, String message, String runId, List<String> files,
                            List<SkippedFile> skipped) {

    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String NO_FILES = "NO_FILES";

    public record SkippedFile(String file, String reason) {
    }

    /** Whether something was started. */
    public boolean started() {
        return IN_PROGRESS.equals(status);
    }
}
