package com.company.catalogsync.integration.parser;

import com.company.catalogsync.exception.EncodingException;
import com.company.catalogsync.model.RawRecord;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import lombok.RequiredArgsConstructor;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/** Reads one JSON object per line (partner API pages saved as NDJSON). Nested values are kept as JSON text. */
@RequiredArgsConstructor
public class NdjsonRecordReader implements RecordReaderFactory.RecordReader {

    private final BufferedReader reader;
    private final JsonMapper json;
    private final int maxRowChars;
    private int lineNo;
    private RawRecord next;

    @Override
    public List<String> header() {
        return List.of();
    }

    @Override
    public boolean hasNext() {
        if (next != null) {
            return true;
        }
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNo++;
                if (line.isBlank()) {
                    continue;
                }
                next = parse(line);
                return true;
            }
            return false;
        } catch (CharacterCodingException e) {
            throw new EncodingException("invalid byte sequence near item " + (lineNo + 1), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private RawRecord parse(String line) {
        if (line.length() > maxRowChars) {
            return RawRecord.malformed(lineNo, line.substring(0, maxRowChars), "Item is longer than " + maxRowChars + " characters");
        }
        try {
            JsonNode node = json.readTree(line);
            if (node == null || !node.isObject()) {
                return RawRecord.malformed(lineNo, line, "Item is not a JSON object");
            }
            Map<String, String> values = new LinkedHashMap<>();
            for (Map.Entry<String, JsonNode> e : node.properties()) {
                JsonNode v = e.getValue();
                values.put(e.getKey(), v == null || v.isNull() ? null : v.isValueNode() ? v.asString() : v.toString());
            }
            return RawRecord.ok(lineNo, values, line);
        } catch (RuntimeException e) {
            return RawRecord.malformed(lineNo, line, "Item is not valid JSON");
        }
    }

    @Override
    public RawRecord next() {
        if (!hasNext()) {
            throw new NoSuchElementException();
        }
        RawRecord r = next;
        next = null;
        return r;
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
