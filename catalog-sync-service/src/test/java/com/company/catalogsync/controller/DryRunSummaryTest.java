package com.company.catalogsync.controller;

import com.company.catalogsync.dto.response.DeactivationPreview;
import com.company.catalogsync.dto.response.DeactivationView;
import com.company.catalogsync.dto.response.UploadReport;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DryRunSummaryTest {

    @Test
    void cleanFile() {
        assertThat(DryRunSummary.of(report(10, 0, null), false, false)).isEqualTo("All 10 rows are valid.");
    }

    @Test
    void rejectedRowsOfLiveProductsWouldSwitchThemOff() {
        assertThat(DryRunSummary.of(report(10, 2, deactivations("UPLOADER", DeactivationView.ROW_REJECTED)), false, true)).isEqualTo(
                "8 of 10 rows are valid, 2 to correct. This exact file was already loaded, so uploading it again unchanged would be refused. "
                        + "This content would switch off 2 of 10 live products, so you would have to confirm it. "
                        + "Correct the rejected rows first: live products whose rows are rejected count as missing.");
    }

    @Test
    void largeSwitchOffNeedsAnAdmin() {
        assertThat(DryRunSummary.of(report(10, 0, deactivations("ADMIN", DeactivationView.NOT_IN_FILE)), false, false))
                .contains("so an admin would have to approve it.").doesNotContain("Correct the rejected rows");
    }

    @Test
    void tooManyRejectsLoadNothing() {
        assertThat(DryRunSummary.of(report(10, 4, null), true, false)).isEqualTo(
                "6 of 10 rows are valid, 4 to correct. An upload would load nothing: 40.00% of the rows are rejected, the limit is 25.00%.");
    }

    @Test
    void refusedFileSaysWhy() {
        var r = new UploadReport("run", "REJECTED_FILE", UploadReport.Result.FILE_REJECTED, "File rejected", "ZUDIO", "f.csv", Map.of(),
                null, null, "F-HEADER", "Column gtin is missing", List.of(), null);
        assertThat(DryRunSummary.of(r, false, false)).isEqualTo("The file would be refused: Column gtin is missing");
    }

    private static DeactivationPreview deactivations(String decidedBy, String reason) {
        return new DeactivationPreview(2, 10, new BigDecimal("20.00"), new BigDecimal("10.00"), decidedBy, null,
                List.of(new DeactivationView("901234567898", "Z9", "Speaker", reason)));
    }

    private static UploadReport report(int total, int rejected, DeactivationPreview d) {
        return new UploadReport("run", "VALIDATED", UploadReport.Result.VALIDATED, "Dry run finished", "ZUDIO", "f.csv",
                Map.of("total", total, "valid", total - rejected, "rejected", rejected), new BigDecimal(rejected * 100 / total + ".00"),
                new BigDecimal("25.00"), null, null, List.of(), d);
    }
}
