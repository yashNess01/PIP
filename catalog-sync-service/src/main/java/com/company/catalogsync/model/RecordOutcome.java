package com.company.catalogsync.model;

import java.util.List;

/** Result of validating one record: either a product or a list of violations. */
public record RecordOutcome(int rowNum, String rawText, CanonicalProduct product, String recordHash,
                            List<Violation> violations, String gtinHint, String skuHint, String rejectRef) {

    public boolean isValid() {
        return violations.isEmpty();
    }
}
