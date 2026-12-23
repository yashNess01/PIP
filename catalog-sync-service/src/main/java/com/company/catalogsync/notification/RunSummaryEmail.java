package com.company.catalogsync.notification;

import com.company.catalogsync.model.RejectLine;
import com.company.catalogsync.model.RunEventPayload;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the supplier's run summary email: counts and the rejects grouped by reason with the fix. The single rows are
 * not repeated in the body; the attached CSV (RejectFileWriter) lists every one with the supplier's own columns,
 * error_description and how_to_fix. Plain text and HTML carry the same content.
 */
public final class RunSummaryEmail {

    private static final String QUARANTINED = "QUARANTINED";
    private static final String REJECTED_FILE = "REJECTED_FILE";

    private RunSummaryEmail() {
    }

    /** One reason with the number of rows it affected, for the grouped summary. */
    public record ReasonGroup(String code, String description, String howToFix, int rows) {
    }

    /** Reasons affecting the most rows first; equal counts by code. */
    public static final Comparator<ReasonGroup> MOST_ROWS_FIRST =
            (a, b) -> a.rows() != b.rows() ? Integer.compare(b.rows(), a.rows()) : a.code().compareTo(b.code());

    public static String attachmentName(RunEventPayload e) {
        return "rejected-rows-" + e.partnerCode() + "-" + e.runId() + ".csv";
    }

    /** Reasons ordered by the number of rows they affect (a row counts once per reason). */
    public static List<ReasonGroup> groups(List<RejectLine> lines) {
        Map<String, List<RejectLine>> byCode = new LinkedHashMap<>();
        lines.forEach(l -> byCode.computeIfAbsent(l.reasonCode(), k -> new ArrayList<>()).add(l));
        return byCode.values().stream()
                .map(ls -> new ReasonGroup(ls.getFirst().reasonCode(), ls.getFirst().description(), ls.getFirst().howToFix(),
                        (int) ls.stream().mapToInt(RejectLine::rowNumber).distinct().count()))
                .sorted(MOST_ROWS_FIRST)
                .toList();
    }

    // ------------------------------------------------------------------ plain text

    public static String text(RunEventPayload e, List<RejectLine> lines) {
        return text(e, groups(lines), true);
    }

    /**
     * attached = false: the rejected rows were too many to attach (EmailNotifier.MAX_ATTACHED_ROWS), so the email
     * says where to download them instead.
     */
    public static String text(RunEventPayload e, List<ReasonGroup> groups, boolean attached) {
        StringBuilder sb = new StringBuilder();
        sb.append("Hello,\n\nHere is the result of your catalog update.\n\n");
        sb.append("Partner:     ").append(e.partnerName()).append(" (").append(e.partnerCode()).append(")\n");
        sb.append("File:        ").append(nz(e.fileName())).append('\n');
        sb.append("Received at: ").append(nz(e.startedAt())).append(" (UTC)\n");
        sb.append("Run id:      ").append(e.runId()).append('\n');
        sb.append("Status:      ").append(e.statusText()).append("\n\n");
        var c = e.counts();
        sb.append("Rows received: ").append(c.get("total")).append('\n');
        sb.append("Loaded:        ").append(loaded(e))
                .append(" (new ").append(c.get("inserted")).append(", updated ").append(c.get("updated"))
                .append(", unchanged ").append(c.get("unchanged")).append(")\n");
        sb.append("Rejected:      ").append(c.get("rejected")).append('\n');
        sb.append("Deactivated:   ").append(c.get("deactivated")).append("\n\n");
        if (e.errorMessage() != null) {
            sb.append("Detail: ").append(e.errorMessage()).append("\n\n");
        }
        if (!groups.isEmpty()) {
            sb.append("WHY ROWS WERE REJECTED\n");
            for (ReasonGroup g : groups) {
                sb.append("  - ").append(g.description()).append(" [").append(g.code()).append("]: ")
                        .append(g.rows()).append(g.rows() == 1 ? " row" : " rows").append('\n');
                sb.append("    How to fix: ").append(nz(g.howToFix())).append('\n');
            }
            sb.append('\n');
            if (attached) {
                sb.append("ATTACHED FILE: ").append(attachmentName(e)).append('\n');
                sb.append("It lists every rejected row with its row number, what is wrong and how to fix it.\n");
            } else {
                sb.append("REJECTED ROWS FILE: too many rows to attach to an email (").append(e.counts().get("rejected"))
                        .append(" rows). Download it with your API key:\n");
                sb.append("  GET ").append(exportLink(e)).append('\n');
                sb.append("It lists every rejected row with its row number, what is wrong and how to fix it.\n");
            }
            if (REJECTED_FILE.equals(e.status())) {
                sb.append("Nothing was loaded, so correct the rows in your own file and send the whole file again.\n");
            } else {
                sb.append("To resend only the fixed rows: correct the values in this file and upload it as it is with\n");
                sb.append("?resubmitOf=").append(e.runId()).append(". Keep reject_ref; row_number, error_description and how_to_fix are ignored.\n");
            }
            if (QUARANTINED.equals(e.status())) {
                sb.append("This run is on hold, so nothing was loaded yet: resend the fixed rows this way only after it is\n");
                sb.append("confirmed or approved. If it is cancelled or discarded, correct the rows in your own file and send the whole file again.\n");
            }
            sb.append('\n');
        }
        sb.append("Run details:   ").append(e.links().get("run")).append('\n');
        sb.append("File template: ").append(e.links().get("template")).append("\n\n");
        sb.append("Links need your own credentials. This email contains your own rows only and goes only to your registered contacts.\n");
        return sb.toString();
    }

    // ------------------------------------------------------------------ HTML

    public static String html(RunEventPayload e, List<RejectLine> lines) {
        return html(e, groups(lines), true);
    }

    public static String html(RunEventPayload e, List<ReasonGroup> groups, boolean attached) {
        var c = e.counts();
        boolean rejected = !groups.isEmpty();
        StringBuilder h = new StringBuilder(8_192);
        h.append("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"><title>").append(esc(e.partnerName())).append("</title></head>");
        h.append("<body style=\"font-family:Segoe UI,Arial,sans-serif;font-size:14px;color:#1f2933;margin:0;padding:16px\">");
        h.append("<p>Hello,</p><p>Here is the result of your catalog update.</p>");
        String colour = "SUCCEEDED".equals(e.status()) ? "#1b7f3b" : rejected || "COMPLETED_WITH_REJECTS".equals(e.status()) ? "#b26b00" : "#b42318";
        h.append("<p style=\"font-size:16px;font-weight:600;color:").append(colour).append("\">").append(esc(e.statusText())).append("</p>");
        h.append("<table style=\"border-collapse:collapse;margin-bottom:16px\">");
        kv(h, "Partner", e.partnerName() + " (" + e.partnerCode() + ")");
        kv(h, "File", nz(e.fileName()));
        kv(h, "Received at", nz(e.startedAt()) + " (UTC)");
        kv(h, "Run id", e.runId());
        h.append("</table>");
        h.append("<table style=\"border-collapse:collapse;margin-bottom:16px\"><tr>");
        stat(h, "Rows received", c.get("total"), "#1f2933");
        stat(h, "Loaded", loaded(e), "#1b7f3b");
        stat(h, "Rejected", c.get("rejected"), c.getOrDefault("rejected", 0) > 0 ? "#b42318" : "#1f2933");
        stat(h, "Deactivated", c.get("deactivated"), "#1f2933");
        h.append("</tr></table>");
        h.append("<p style=\"color:#52606d;margin-top:0\">Loaded: ").append(c.get("inserted")).append(" new, ")
                .append(c.get("updated")).append(" updated, ").append(c.get("unchanged")).append(" unchanged.</p>");
        if (e.errorMessage() != null) {
            h.append("<p><b>Detail:</b> ").append(esc(e.errorMessage())).append("</p>");
        }
        if (rejected) {
            h.append("<h3 style=\"margin:20px 0 8px\">Why rows were rejected</h3>");
            h.append("<table style=\"border-collapse:collapse\">");
            h.append("<tr>").append(th("Reason")).append(th("Rows")).append(th("How to fix")).append("</tr>");
            for (ReasonGroup g : groups) {
                h.append("<tr>").append(td(esc(g.description()) + "<br><span style=\"color:#7b8794;font-size:12px\">"
                        + esc(g.code()) + "</span>")).append(td(String.valueOf(g.rows()))).append(td(esc(nz(g.howToFix())))).append("</tr>");
            }
            h.append("</table>");
            if (attached) {
                h.append("<h3 style=\"margin:20px 0 4px\">Attached file</h3>");
                h.append("<p style=\"margin-top:4px\"><b>").append(esc(attachmentName(e)))
                        .append("</b> lists every rejected row with its row number, what is wrong and how to fix it.");
            } else {
                h.append("<h3 style=\"margin:20px 0 4px\">Rejected rows file</h3>");
                h.append("<p style=\"margin-top:4px\">There are too many rows to attach to an email (")
                        .append(c.get("rejected")).append(" rows). Download the file with your API key: <code>GET ")
                        .append(esc(exportLink(e))).append("</code>. It lists every rejected row with its row number, "
                                + "what is wrong and how to fix it.");
            }
            if (REJECTED_FILE.equals(e.status())) {
                h.append(" Nothing was loaded, so correct the rows in your own file and send the whole file again.");
            } else {
                h.append(" To resend only the fixed rows, correct the values in this file and upload it as it is ")
                        .append("with <code>?resubmitOf=").append(esc(e.runId())).append("</code>. Keep <code>reject_ref</code>; the other ")
                        .append("information columns are ignored.");
            }
            if (QUARANTINED.equals(e.status())) {
                h.append(" This run is on hold, so nothing was loaded yet: resend the fixed rows this way only after it is "
                        + "confirmed or approved. If it is cancelled or discarded, correct the rows in your own file and send the whole file again.");
            }
            h.append("</p>");
        }
        h.append("<p><a href=\"").append(esc(e.links().get("run"))).append("\">Run details</a> &middot; <a href=\"")
                .append(esc(e.links().get("template"))).append("\">File template</a></p>");
        h.append("<p style=\"color:#7b8794;font-size:12px\">Links need your own credentials. This email contains your own rows only "
                + "and goes only to your registered contacts.</p>");
        h.append("</body></html>");
        return h.toString();
    }

    // ------------------------------------------------------------------ helpers

    /** The rejects export of the run (needs the partner's own credentials). */
    static String exportLink(RunEventPayload e) {
        String link = e.links().get("rejects");
        return link != null ? link : e.links().get("run") + "/rejects/export";
    }

    private static int loaded(RunEventPayload e) {
        var c = e.counts();
        return c.getOrDefault("inserted", 0) + c.getOrDefault("updated", 0) + c.getOrDefault("unchanged", 0);
    }

    private static void kv(StringBuilder h, String k, String v) {
        h.append("<tr><td style=\"padding:2px 16px 2px 0;color:#52606d\">").append(esc(k)).append("</td><td>")
                .append(esc(v)).append("</td></tr>");
    }

    private static void stat(StringBuilder h, String label, Integer value, String colour) {
        h.append("<td style=\"padding:8px 16px;border:1px solid #d9e2ec;text-align:center\"><div style=\"font-size:20px;font-weight:600;color:")
                .append(colour).append("\">").append(value == null ? 0 : value).append("</div><div style=\"color:#52606d;font-size:12px\">")
                .append(esc(label)).append("</div></td>");
    }

    private static String th(String s) {
        return "<th style=\"text-align:left;padding:6px 8px;border:1px solid #d9e2ec;background:#f0f4f8\">" + esc(s) + "</th>";
    }

    private static String td(String html) {
        return "<td style=\"padding:6px 8px;border:1px solid #d9e2ec;vertical-align:top\">" + html + "</td>";
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '&' -> sb.append("&amp;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String nz(String s) {
        return s == null ? "-" : s;
    }
}
