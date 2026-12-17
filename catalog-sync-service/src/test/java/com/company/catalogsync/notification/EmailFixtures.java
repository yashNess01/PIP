package com.company.catalogsync.notification;

import com.company.catalogsync.model.RejectLine;
import com.company.catalogsync.model.RunEventPayload;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A run summary event and the rejected rows of the AMBIENT sample used in the email tests. */
final class EmailFixtures {

    static final String RUN = "7c1e5d2a-3b4f-4c6d-9e8f-0a1b2c3d4e5f";

    private EmailFixtures() {
    }

    static RunEventPayload summary(int total, int rejected) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("total", total);
        counts.put("valid", total - rejected);
        counts.put("rejected", rejected);
        counts.put("inserted", total - rejected);
        counts.put("updated", 0);
        counts.put("unchanged", 0);
        counts.put("deactivated", 0);
        Map<String, String> links = new LinkedHashMap<>();
        links.put("run", "http://localhost:8080/api/v1/runs/" + RUN);
        links.put("rejects", "http://localhost:8080/api/v1/runs/" + RUN + "/rejects/export");
        links.put("template", "http://localhost:8080/api/v1/templates/catalog.csv");
        return new RunEventPayload("RUN_SUMMARY", RUN, "AMBIENT", "Ambient Foods", rejected == 0 ? "SUCCEEDED" : "COMPLETED_WITH_REJECTS",
                rejected == 0 ? "Loaded successfully" : "Loaded with " + rejected + " rejected rows", "LOAD", "UPLOAD",
                "ambient_daily.csv", "2026-12-09T09:15:02Z", counts, BigDecimal.ZERO, List.of(), null, null, links);
    }

    static List<RejectLine> rejects() {
        return List.of(
                new RejectLine(3, "AMB-1002", "901234567899", "gtin", "901234567899", "R-GTIN-CHECKDIGIT",
                        "GTIN check digit does not match (GS1 mod-10)", "gtin 901234567899: check digit should be 8",
                        "Correct the GTIN; the last digit is wrong", "ref-3"),
                new RejectLine(5, "AMB-1004", "901234567905", "currency", "USD", "R-CURRENCY",
                        "Currency is not INR", "currency USD is not accepted; only INR", "Use INR as the currency", "ref-5"),
                new RejectLine(5, "AMB-1004", "901234567905", "unit_of_measure", "BOX", "R-UNIT-OF-MEASURE",
                        "Unit of measure is not in the allowed list", "unit_of_measure BOX is not one of EA, KG, G, L, ML, PACK",
                        "Use one of EA, KG, G, L, ML, PACK", "ref-5"),
                new RejectLine(8, "=HYPERLINK(\"x\")", null, "product_name", "<b>Tea</b>", "R-NAME-LENGTH",
                        "Product name shorter than 3 or longer than 255 characters", null,
                        "Give a product name of 3 to 255 characters", "ref-8"));
    }
}
