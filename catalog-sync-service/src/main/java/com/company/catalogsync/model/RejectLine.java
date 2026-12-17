package com.company.catalogsync.model;

/**
 * One reason why one row was rejected, ready to show to the supplier: where the row is in their file,
 * which value was wrong, the reason in plain words and how to fix it. A row with two problems gives two lines.
 */
public record RejectLine(
        int rowNumber,
        String partnerSku,
        String gtin,
        String field,
        String value,
        String reasonCode,
        String description,
        String detail,
        String howToFix,
        String rejectRef) {
}
