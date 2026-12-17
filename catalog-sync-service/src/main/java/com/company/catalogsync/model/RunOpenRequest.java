package com.company.catalogsync.model;

import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.TriggerType;

/** What to open. */
public record RunOpenRequest(PartnerConfig partner, RunMode mode, TriggerType trigger, SourceType source,
                          String triggeredBy, InputFile input, Long parentRunId, int attempt,
                          String idempotencyKey) {
}
