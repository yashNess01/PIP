package com.company.catalogsync.validation;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.RawRecord;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one file format every partner and every source must use: the canonical template
 * ({@code GET /api/v1/templates/catalog.csv}). There is no per-partner column mapping or value conversion.
 *
 * <ul>
 *   <li>CSV (upload, shared folder, S3): the header must list every template column, spelled exactly as in the
 *       template (lower case), once each, in any order. {@code reject_ref} is the only extra column allowed
 *       (resubmitted fixed rows). Anything else rejects the whole file with F-HEADER. A resubmit
 *       ({@code ?resubmitOf=}) may also keep the information columns of the rejected-rows file
 *       ({@link #RESUBMIT_INFO_COLUMNS}); they are ignored, so the partner can upload that file as it is.</li>
 *   <li>Partner API: every item must use the template field names; an unknown field rejects the run with F-HEADER.
 *       Fields left out of an item count as blank, so the row rules decide (R-REQUIRED for required ones).</li>
 * </ul>
 */
public final class CanonicalFormat {

    /** Columns of the rejected-rows file that a resubmit accepts and ignores. */
    public static final List<String> RESUBMIT_INFO_COLUMNS = List.of("row_number", "error_description", "how_to_fix");

    private CanonicalFormat() {
    }

    /** Checks a CSV header row against the template (a normal upload: no information columns). */
    public static HeaderCheck checkHeader(List<String> header) {
        return checkHeader(header, false);
    }

    /** Checks a CSV header row against the template; a resubmit also accepts {@link #RESUBMIT_INFO_COLUMNS}. */
    public static HeaderCheck checkHeader(List<String> header, boolean resubmit) {
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<String> unknown = new LinkedHashSet<>();
        for (String h : header) {
            String name = h == null ? "" : h.trim();
            if (name.isEmpty()) {
                problems.add("a column has no name");
                continue;
            }
            if (!seen.add(name)) {
                problems.add("column '" + name + "' appears more than once");
            }
            if (CanonicalField.byHeader(name).isEmpty() && !(resubmit && RESUBMIT_INFO_COLUMNS.contains(name))) {
                unknown.add(name);
            }
        }
        unknown.forEach(name -> problems.add("column '" + name + "' is not in the template"));
        for (CanonicalField f : CanonicalField.templateColumns()) {
            if (!seen.contains(f.header())) {
                problems.add("template column '" + f.header() + "' is missing");
            }
        }
        return new HeaderCheck(problems);
    }

    /** Field names of one partner API item that are not template fields. */
    public static List<String> unknownFields(Collection<String> fieldNames) {
        return fieldNames.stream().filter(n -> CanonicalField.byHeader(n).isEmpty()).toList();
    }

    /** A parsed row (already checked against the template) as canonical field values. */
    public static CanonicalRecord toRecord(RawRecord raw) {
        Map<CanonicalField, String> values = new EnumMap<>(CanonicalField.class);
        raw.values().forEach((column, value) -> CanonicalField.byHeader(column).ifPresent(f -> values.put(f, value)));
        return new CanonicalRecord(raw.rowNum(), raw.rawText(), values);
    }

    public record HeaderCheck(List<String> problems) {
        public boolean ok() {
            return problems.isEmpty();
        }
    }
}
