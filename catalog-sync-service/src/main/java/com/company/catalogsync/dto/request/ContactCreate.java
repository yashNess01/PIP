package com.company.catalogsync.dto.request;

public record ContactCreate(String name, String email, Boolean notifySummary, Boolean notifyFailures) {
}
