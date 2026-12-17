package com.company.catalogsync.export;

import com.company.catalogsync.entity.ReasonCodeEntity;
import com.company.catalogsync.entity.RejectedRecordEntity;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.enums.Resolution;
import com.company.catalogsync.repository.ReasonCodeRepository;
import com.company.catalogsync.repository.RejectedRecordRepository;
import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.util.CsvCells;
import com.company.catalogsync.validation.CanonicalFormat;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The one rejected-rows file, used both as the run summary email attachment and by
 * {@code GET /runs/{id}/rejects/export}. One line per rejected row:
 * <pre>row_number, reject_ref, &lt;every template column as the partner sent it&gt;, error_description, how_to_fix</pre>
 * The partner corrects the values in place and uploads the same file with {@code ?resubmitOf=<runId>}; a resubmit
 * accepts and ignores row_number, error_description and how_to_fix ({@link CanonicalFormat#RESUBMIT_INFO_COLUMNS}).
 * Works for CSV runs (columns matched by the archived header) and partner API runs (fields of the JSON item).
 */
@Component
@RequiredArgsConstructor
public class RejectFileWriter {

    public static final String ROW_NUMBER = "row_number";
    public static final String ERROR_DESCRIPTION = "error_description";
    public static final String HOW_TO_FIX = "how_to_fix";
    private static final TypeReference<List<Map<String, String>>> REASONS = new TypeReference<>() { };
    private static final int PAGE = 1000;

    private final RejectedRecordRepository rejects;
    private final ReasonCodeRepository reasonCodes;
    private final ObjectStorage storage;
    private final JsonMapper json;

    /** The whole file in memory, open rejects only (for an email attachment). */
    public byte[] toBytes(SyncRunEntity run) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            write(run, false, out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /** Streams the file. Open rejects only unless includeResolved. UTF-8 with BOM so Excel opens it correctly. */
    public void write(SyncRunEntity run, boolean includeResolved, OutputStream out) throws IOException {
        boolean csvInput = run.getRawLocation() == null || InputFormat.fromLocation(run.getRawLocation()) == InputFormat.CSV;
        List<String> header = csvInput ? originalHeader(run) : null;
        Map<String, ReasonCodeEntity> codes = new HashMap<>();
        reasonCodes.findAll().forEach(rc -> codes.put(rc.getCode(), rc));
        List<CanonicalField> columns = CanonicalField.templateColumns();

        Writer w = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        w.write('﻿');
        w.write(ROW_NUMBER + "," + CanonicalField.REJECT_REF.header());
        for (CanonicalField f : columns) {
            w.write(',');
            w.write(f.header());
        }
        w.write("," + ERROR_DESCRIPTION + "," + HOW_TO_FIX + "\r\n");
        int pageNo = 0;
        Page<RejectedRecordEntity> page;
        do {
            page = rejects.findAll((root, q, cb) -> includeResolved
                    ? cb.equal(root.get("runId"), run.getId())
                    : cb.and(cb.equal(root.get("runId"), run.getId()), cb.equal(root.get("resolution"), Resolution.OPEN)),
                    PageRequest.of(pageNo++, PAGE, Sort.by("rowNum")));
            for (RejectedRecordEntity r : page.getContent()) {
                Map<String, String> values = csvInput ? fromCsv(header, r.getRawRecord()) : fromJson(r.getRawRecord());
                w.write(Integer.toString(r.getRowNum()));
                w.write(',');
                w.write(CsvCells.cell(r.getRejectRef()));
                for (CanonicalField f : columns) {
                    w.write(',');
                    w.write(values == null ? "" : CsvCells.cell(values.get(f.header())));
                }
                List<Map<String, String>> reasons = reasons(r);
                String description = errorDescription(reasons, codes);
                if (values == null) {
                    description += "; the row could not be split into columns, as sent: " + r.getRawRecord();
                }
                w.write(',');
                w.write(CsvCells.cell(description));
                w.write(',');
                w.write(CsvCells.cell(howToFix(reasons, codes)));
                w.write("\r\n");
            }
            w.flush();
        } while (page.hasNext());
        w.flush();
    }

    /** Every problem of the row in plain words: "field: description - detail; ...". */
    static String errorDescription(List<Map<String, String>> reasons, Map<String, ReasonCodeEntity> codes) {
        List<String> parts = new ArrayList<>();
        for (Map<String, String> reason : reasons) {
            String code = reason.get("code");
            ReasonCodeEntity rc = codes.get(code);
            StringBuilder sb = new StringBuilder();
            if (reason.get("field") != null && !reason.get("field").isBlank()) {
                sb.append(reason.get("field")).append(": ");
            }
            sb.append(rc == null ? code : rc.getDescription());
            String detail = reason.get("message");
            if (detail != null && !detail.isBlank()) {
                sb.append(" - ").append(detail);
            }
            sb.append(" [").append(code).append(']');
            parts.add(sb.toString());
        }
        return String.join("; ", parts);
    }

    /** The fixes for the row in one line; numbered when the row has more than one problem. */
    static String howToFix(List<Map<String, String>> reasons, Map<String, ReasonCodeEntity> codes) {
        Set<String> fixes = new LinkedHashSet<>();
        for (Map<String, String> reason : reasons) {
            ReasonCodeEntity rc = codes.get(reason.get("code"));
            if (rc != null && rc.getPartnerAction() != null && !rc.getPartnerAction().isBlank()) {
                fixes.add(rc.getPartnerAction().trim());
            }
        }
        if (fixes.size() <= 1) {
            return fixes.isEmpty() ? "" : fixes.iterator().next();
        }
        StringBuilder sb = new StringBuilder();
        int i = 0;
        for (String fix : fixes) {
            if (i > 0) {
                sb.append(' ');
            }
            sb.append(++i).append(") ").append(fix);
        }
        return sb.toString();
    }

    private List<Map<String, String>> reasons(RejectedRecordEntity r) {
        List<Map<String, String>> reasons = r.getReasons() == null ? List.of() : json.readValue(r.getReasons(), REASONS);
        return reasons.isEmpty() ? List.of(Map.of("code", r.getPrimaryReasonCode())) : reasons;
    }

    /** Column name -> value for a CSV row, by the archived header; null if the row cannot be split. */
    static Map<String, String> fromCsv(List<String> header, String raw) {
        if (header == null || raw == null) {
            return null;
        }
        List<String> fields = CsvCells.split(raw);
        if (fields == null) {
            return null;
        }
        Map<String, String> values = new HashMap<>();
        for (int i = 0; i < header.size() && i < fields.size(); i++) {
            values.putIfAbsent(header.get(i).trim(), fields.get(i));
        }
        return values;
    }

    /** Field name -> value for a partner API item; null if it is not a JSON object. */
    private Map<String, String> fromJson(String raw) {
        if (raw == null) {
            return null;
        }
        try {
            JsonNode node = json.readTree(raw);
            if (node == null || !node.isObject()) {
                return null;
            }
            Map<String, String> values = new HashMap<>();
            for (CanonicalField f : CanonicalField.templateColumns()) {
                JsonNode v = node.get(f.header());
                if (v != null && !v.isNull()) {
                    values.put(f.header(), v.isValueNode() ? v.asString() : v.toString());
                }
            }
            return values;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private List<String> originalHeader(SyncRunEntity run) {
        if (run.getRawLocation() == null) {
            return null;
        }
        try (BufferedReader r = new BufferedReader(new InputStreamReader(storage.open(run.getRawLocation()), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            if (line == null || line.isBlank()) {
                return null;
            }
            return CsvCells.split(line.startsWith("﻿") ? line.substring(1) : line);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
