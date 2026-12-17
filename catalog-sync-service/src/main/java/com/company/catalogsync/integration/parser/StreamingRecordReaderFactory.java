package com.company.catalogsync.integration.parser;

import com.company.catalogsync.enums.InputFormat;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Opens CSV or NDJSON inputs with a strict UTF-8 decoder (invalid bytes raise F-ENCODING). */
@Component
@RequiredArgsConstructor
public class StreamingRecordReaderFactory implements RecordReaderFactory {

    private final JsonMapper json;

    @Override
    public RecordReader open(Path file, InputFormat format, int maxRowBytes) throws IOException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(file), decoder), 64 * 1024);
        return switch (format) {
            case CSV -> new CsvRecordReader(reader, maxRowBytes);
            case NDJSON -> new NdjsonRecordReader(reader, json, maxRowBytes);
        };
    }
}
