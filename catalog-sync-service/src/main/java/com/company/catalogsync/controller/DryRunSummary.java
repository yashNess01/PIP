package com.company.catalogsync.controller;

import com.company.catalogsync.dto.response.DeactivationPreview;
import com.company.catalogsync.dto.response.DeactivationView;
import com.company.catalogsync.dto.response.UploadReport;

import java.util.ArrayList;
import java.util.List;

/** Says in plain words what a dry run found, what uploading the file would do, and what to do next. */
final class DryRunSummary {

    private DryRunSummary() {
    }

    static String of(UploadReport r, boolean tooManyRejects, boolean alreadyLoaded) {
        if (r.result() != UploadReport.Result.VALIDATED) {
            return "The file would be refused: " + (r.errorMessage() == null ? r.message() : r.errorMessage());
        }
        int total = r.counts().get("total");
        int rejected = r.counts().get("rejected");
        DeactivationPreview d = r.deactivations();
        List<String> s = new ArrayList<>();
        s.add(rejected == 0 ? "All " + total + " rows are valid."
                : r.counts().get("valid") + " of " + total + " rows are valid, " + rejected + " to correct.");
        if (alreadyLoaded) {
            s.add("This exact file was already loaded, so uploading it again unchanged would be refused.");
        }
        if (tooManyRejects) {
            s.add("An upload would load nothing: " + r.rejectRatio().toPlainString() + "% of the rows are rejected, the limit is "
                    + r.rejectThresholdPct().toPlainString() + "%.");
        } else if (d != null) {
            s.add("This content would switch off " + d.total() + " of " + d.activeProducts() + " live products"
                    + (d.decidedBy() == null ? "." : DeactivationPreview.UPLOADER.equals(d.decidedBy())
                    ? ", so you would have to confirm it." : ", so an admin would have to approve it."));
            if (d.products().stream().anyMatch(p -> DeactivationView.ROW_REJECTED.equals(p.reason()))) {
                s.add("Correct the rejected rows first: live products whose rows are rejected count as missing.");
            }
        }
        return String.join(" ", s);
    }
}
