package com.company.catalogsync.dto.request;

import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.enums.TriggerType;

import java.time.Instant;

public record RunFilter(String partnerCode, RunStatus status, TriggerType trigger, Instant from, Instant to) {
}
