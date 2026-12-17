package com.company.catalogsync.dto.response;

public record ContactView(Long id, String name, String email, boolean notifySummary, boolean notifyFailures) {
}
