package com.company.catalogsync.dto.response;

public record ReasonCodeView(String code, String level, String field, String description, String partnerAction,
                             String runOutcome) {
}
