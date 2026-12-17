package com.company.catalogsync.validation.rules;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.Violation;
import com.company.catalogsync.validation.ValidationRule;

import java.net.URI;
import java.util.List;

/** R-URL: absolute https URL up to 1,000 characters. */
public class ImageUrlRule implements ValidationRule {

    private static final int MAX = 1000;

    @Override
    public int order() {
        return 300;
    }

    @Override
    public List<RuleDescription> describe() {
        return List.of(new RuleDescription(ReasonCode.R_URL, "image_url", "Absolute https URL, up to " + MAX + " characters"));
    }

    @Override
    public void validate(CanonicalRecord record, List<Violation> violations) {
        String url = record.get(CanonicalField.IMAGE_URL);
        if (url != null && !isHttpsUrl(url)) {
            violations.add(Violation.of(ReasonCode.R_URL, "image_url", "image_url must be an absolute https URL", url));
        }
    }

    static boolean isHttpsUrl(String url) {
        if (url.length() > MAX) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (Exception e) {
            return false;
        }
    }
}
