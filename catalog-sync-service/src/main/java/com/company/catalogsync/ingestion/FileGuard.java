package com.company.catalogsync.ingestion;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.enums.ReasonCode;
import com.company.catalogsync.enums.RunStatus;
import com.company.catalogsync.exception.EncodingException;
import com.company.catalogsync.integration.parser.RecordReaderFactory;
import com.company.catalogsync.model.InputFile;
import com.company.catalogsync.model.RawRecord;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.repository.SyncRunRepository;
import com.company.catalogsync.repository.jdbc.RunJdbcRepository;
import com.company.catalogsync.validation.CanonicalFormat;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

/**
 * File-level rules (design section 8.1): type, size, encoding, header, row count, duplicate file.
 * Every source must use the canonical template ({@link CanonicalFormat}); there is no per-partner mapping.
 * A failure decides the run as REJECTED_FILE or SKIPPED_DUPLICATE; nothing else is processed.
 */
@Component
@RequiredArgsConstructor
public class FileGuard {

    private final RecordReaderFactory readers;
    private final RunJdbcRepository runJdbc;
    private final SyncRunRepository runs;
    private final CatalogSyncProperties props;

    public RunContext check(RunContext ctx) throws IOException {
        if (ctx.isDecided()) {
            return ctx;
        }
        InputFile in = ctx.input();
        if (in.format() == InputFormat.CSV) {
            if (in.size() > in.maxSize()) {
                return reject(ctx, ReasonCode.F_SIZE, "File is " + in.size() + " bytes; the limit is " + in.maxSize());
            }
            if (in.fileName() == null || !in.fileName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
                return reject(ctx, ReasonCode.F_TYPE, "File name must end with .csv");
            }
            String sniff = sniff(in);
            if (sniff != null) {
                return reject(ctx, ReasonCode.F_TYPE, sniff);
            }
        }
        int rows = 0;
        int maxRows = props.limits().maxRows();
        try (RecordReaderFactory.RecordReader reader = readers.open(in.path(), in.format(), props.limits().maxRowBytes())) {
            if (in.format() == InputFormat.CSV) {
                if (reader.header().isEmpty()) {
                    return reject(ctx, ReasonCode.F_HEADER, "Header row is missing");
                }
                CanonicalFormat.HeaderCheck header = CanonicalFormat.checkHeader(reader.header(), ctx.isResubmit());
                if (!header.ok()) {
                    return reject(ctx, ReasonCode.F_HEADER, String.join("; ", header.problems()));
                }
            }
            while (reader.hasNext()) {
                RawRecord row = reader.next();
                rows++;
                if (in.format() == InputFormat.NDJSON && !row.isMalformed()) {
                    List<String> unknown = CanonicalFormat.unknownFields(row.values().keySet());
                    if (!unknown.isEmpty()) {
                        return reject(ctx, ReasonCode.F_HEADER, "API item " + rows + " has fields that are not in the template: "
                                + String.join(", ", unknown));
                    }
                }
                if (in.format() == InputFormat.CSV && rows > maxRows) {
                    return reject(ctx, ReasonCode.F_ROWS, "File has more than " + maxRows + " data rows");
                }
            }
        } catch (EncodingException e) {
            return reject(ctx, ReasonCode.F_ENCODING, "File is not valid UTF-8: " + e.getMessage());
        }
        if (rows == 0) {
            return reject(ctx, ReasonCode.F_EMPTY, "File has no data rows");
        }
        if (in.sha256() != null) {
            var original = runJdbc.findIngestedRun(ctx.partner().id(), in.sha256());
            if (original.isPresent()) {
                if (ctx.isDryRun()) {
                    ctx.duplicateOfRunId(original.get()); // reported as a warning only
                } else {
                    ctx.duplicateOfRunId(original.get());
                    String originalUuid = runs.findById(original.get()).map(r -> r.getRunUuid()).orElse("?");
                    ctx.decide(RunStatus.SKIPPED_DUPLICATE, ReasonCode.F_DUPLICATE,
                            "Same file content was already processed by run " + originalUuid);
                }
            }
        }
        return ctx;
    }

    /** Detects archives, Excel and binary content behind a .csv name. */
    static String sniff(InputFile in) throws IOException {
        try (InputStream is = Files.newInputStream(in.path())) {
            return sniff(is);
        }
    }

    /** Same check on the first bytes of a stream; the caller closes it. */
    static String sniff(InputStream is) throws IOException {
        byte[] head = new byte[8192];
        int n = is.readNBytes(head, 0, head.length);
        if (n >= 4 && head[0] == 'P' && head[1] == 'K' && head[2] == 3 && head[3] == 4) {
            return "File is a zip archive or an Office file (Excel, Word), not CSV";
        }
        if (n >= 4 && (head[0] & 0xFF) == 0xD0 && (head[1] & 0xFF) == 0xCF && (head[2] & 0xFF) == 0x11 && (head[3] & 0xFF) == 0xE0) {
            return "File is an old Office file (Excel, Word), not CSV";
        }
        if (n >= 2 && head[0] == 0x1F && (head[1] & 0xFF) == 0x8B) {
            return "File is gzip compressed, not CSV";
        }
        for (int i = 0; i < n; i++) {
            if (head[i] == 0) {
                return "File contains binary data";
            }
        }
        return null;
    }

    private static RunContext reject(RunContext ctx, ReasonCode code, String message) {
        ctx.decide(RunStatus.REJECTED_FILE, code, message);
        return ctx;
    }
}
