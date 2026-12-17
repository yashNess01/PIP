package com.company.catalogsync.dto.request;

import java.time.Instant;

public record RejectSearch(String partnerCode, String gtin, String sku, String reasonCode, Instant from, Instant to) {
}
