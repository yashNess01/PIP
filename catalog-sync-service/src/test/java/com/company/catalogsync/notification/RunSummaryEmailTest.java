package com.company.catalogsync.notification;

import com.company.catalogsync.model.RejectLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Run summary email: reasons in the body, rows in the attached file")
class RunSummaryEmailTest {

    @Test
    void bodyGroupsTheReasonsAndLeavesTheRowsToTheAttachment() {
        String text = RunSummaryEmail.text(EmailFixtures.summary(10, 3), EmailFixtures.rejects());
        String html = RunSummaryEmail.html(EmailFixtures.summary(10, 3), EmailFixtures.rejects());

        assertThat(text).contains("WHY ROWS WERE REJECTED", "  - Currency is not INR [R-CURRENCY]: 1 row",
                "    How to fix: Correct the GTIN; the last digit is wrong",
                "rejected-rows-AMBIENT-" + EmailFixtures.RUN + ".csv", "?resubmitOf=" + EmailFixtures.RUN);
        assertThat(html).contains("Why rows were rejected", ">How to fix<", "R-UNIT-OF-MEASURE", "Attached file");
        // no list of single rows, so no partner SKU or value in the body
        assertThat(text).doesNotContain("REJECTED ROWS", "AMB-1002", "Value sent");
        assertThat(html).doesNotContain(">Rejected rows", "AMB-1002", "Value sent");
    }

    @Test
    void cleanRunHasNoRejectSections() {
        String text = RunSummaryEmail.text(EmailFixtures.summary(10, 0), List.of());
        assertThat(text).contains("Loaded successfully", "Rows received: 10").doesNotContain("REJECTED ROWS", "WHY ROWS");
    }

    @Test
    void manyRowsWithTheSameProblemStayOneLine() {
        List<RejectLine> many = new ArrayList<>();
        for (int row = 2; row < 2 + 30; row++) {
            many.add(new RejectLine(row, "SKU-" + row, null, "price", "abc", "R-PRICE-FORMAT", "Price is not a plain decimal",
                    null, "Send prices like 48999.00", "ref-" + row));
        }
        assertThat(RunSummaryEmail.text(EmailFixtures.summary(40, 30), many))
                .contains("Price is not a plain decimal [R-PRICE-FORMAT]: 30 rows").doesNotContain("SKU-");
    }

    @Test
    void groupsAreOrderedByRowsAffected() {
        var groups = RunSummaryEmail.groups(EmailFixtures.rejects());
        assertThat(groups).extracting(RunSummaryEmail.ReasonGroup::rows).containsOnly(1);
        assertThat(groups).extracting(RunSummaryEmail.ReasonGroup::code)
                .containsExactly("R-CURRENCY", "R-GTIN-CHECKDIGIT", "R-NAME-LENGTH", "R-UNIT-OF-MEASURE");
    }

    @Test
    void htmlIsEscaped() {
        var line = new RejectLine(2, "S", null, "price", "x", "R-PRICE-FORMAT", "Price <b>bad</b>", null, "Use 1 & 2", "ref");
        assertThat(RunSummaryEmail.html(EmailFixtures.summary(10, 1), List.of(line)))
                .contains("Price &lt;b&gt;bad&lt;/b&gt;", "Use 1 &amp; 2").doesNotContain("<b>bad</b>");
    }

    @Test
    void filesAreAttachedInsteadOfAnExportLinkAndHeldRunsSayWhenToResend() {
        var loaded = EmailFixtures.summary(10, 3);
        String text = RunSummaryEmail.text(loaded, EmailFixtures.rejects());
        assertThat(text).contains("ATTACHED FILE: rejected-rows-AMBIENT-" + EmailFixtures.RUN + ".csv", "upload it as it is", "?resubmitOf=" + EmailFixtures.RUN)
                .doesNotContain("rejects/export", "on hold");
        assertThat(RunSummaryEmail.html(loaded, EmailFixtures.rejects())).contains("Attached file", "rejected-rows-AMBIENT-")
                .doesNotContain("rejects/export");

        var held = new com.company.catalogsync.model.RunEventPayload("RUN_SUMMARY", EmailFixtures.RUN, "AMBIENT", "Ambient Foods",
                "QUARANTINED", "Held for review", "LOAD", "UPLOAD", "ambient_daily.csv", "2026-12-09T09:15:02Z", loaded.counts(),
                java.math.BigDecimal.ZERO, List.of(), "F-THRESHOLD", null, loaded.links());
        assertThat(RunSummaryEmail.text(held, EmailFixtures.rejects())).contains("on hold", "confirmed or approved");

        var refused = new com.company.catalogsync.model.RunEventPayload("RUN_SUMMARY", EmailFixtures.RUN, "AMBIENT", "Ambient Foods",
                "REJECTED_FILE", "File rejected", "LOAD", "UPLOAD", "ambient_daily.csv", "2026-12-09T09:15:02Z", loaded.counts(),
                java.math.BigDecimal.ZERO, List.of(), "F-THRESHOLD", null, loaded.links());
        assertThat(RunSummaryEmail.text(refused, EmailFixtures.rejects())).contains("send the whole file again").doesNotContain("?resubmitOf=");
        assertThat(RunSummaryEmail.html(refused, EmailFixtures.rejects())).contains("send the whole file again").doesNotContain("?resubmitOf=");
    }
}
