package com.company.catalogsync.integration.parser;

import com.company.catalogsync.exception.EncodingException;
import com.company.catalogsync.model.RawRecord;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Streaming RFC 4180 CSV reader that keeps each row's original text (for the rejects export) and
 * reports broken rows instead of failing: wrong column count, broken quoting, over-long rows.
 * Row numbers match a spreadsheet: the header is row 1.
 */
public class CsvRecordReader implements RecordReaderFactory.RecordReader {

    private final Reader reader;
    private final int maxRowChars;
    private final char[] buf = new char[16 * 1024];
    private int pos;
    private int len;
    private boolean eof;
    private int rowNum;
    private final List<String> header;
    private RawRecord next;

    public CsvRecordReader(Reader reader, int maxRowChars) {
        this.reader = reader;
        this.maxRowChars = maxRowChars;
        Row first = readRow();
        if (first == null) {
            header = List.of();
        } else {
            rowNum = 1;
            List<String> h = new ArrayList<>(first.fields);
            if (!h.isEmpty() && !h.getFirst().isEmpty() && h.getFirst().charAt(0) == '﻿') {
                h.set(0, h.getFirst().substring(1));
            }
            header = h.stream().map(String::trim).toList();
        }
    }

    @Override
    public List<String> header() {
        return header;
    }

    @Override
    public boolean hasNext() {
        if (next != null) {
            return true;
        }
        if (header.isEmpty()) {
            return false;
        }
        while (true) {
            Row row = readRow();
            if (row == null) {
                return false;
            }
            rowNum++;
            if (row.isBlank()) {
                continue;
            }
            next = toRecord(row);
            return true;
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

    private RawRecord toRecord(Row row) {
        if (row.problem != null) {
            return RawRecord.malformed(rowNum, row.raw, row.problem);
        }
        if (row.fields.size() != header.size()) {
            return RawRecord.malformed(rowNum, row.raw,
                    "Row has " + row.fields.size() + " columns; the header has " + header.size());
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            values.put(header.get(i), row.fields.get(i));
        }
        return RawRecord.ok(rowNum, values, row.raw);
    }

    private static final class Row {
        final List<String> fields = new ArrayList<>();
        String raw;
        String problem;

        boolean isBlank() {
            return problem == null && fields.size() <= 1 && (fields.isEmpty() || fields.getFirst().isBlank());
        }
    }

    /** Reads one record; null at end of input. */
    private Row readRow() {
        if (!fill()) {
            return null;
        }
        Row row = new Row();
        StringBuilder raw = new StringBuilder(256);
        StringBuilder field = new StringBuilder(64);
        boolean inQuotes = false;
        boolean quotedClosed = false;
        boolean tooLong = false;
        while (true) {
            if (!fill()) {
                if (inQuotes && row.problem == null) {
                    row.problem = "Broken quoting: a quoted value is not closed";
                }
                break;
            }
            char c = buf[pos++];
            if (raw.length() < maxRowChars) {
                raw.append(c);
            } else if (!tooLong) {
                tooLong = true;
                row.problem = "Row is longer than " + maxRowChars + " characters";
            }
            if (tooLong) {
                if (c == '\n') {
                    break; // resynchronise on the next line, whatever the quoting
                }
                continue;
            }
            if (inQuotes) {
                if (c == '"') {
                    if (peek() == '"') {
                        pos++;
                        raw.append('"');
                        field.append('"');
                    } else {
                        inQuotes = false;
                        quotedClosed = true;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }
            if (c == ',') {
                row.fields.add(field.toString());
                field.setLength(0);
                quotedClosed = false;
            } else if (c == '\n') {
                break;
            } else if (c == '\r') {
                if (peek() == '\n') {
                    pos++;
                    raw.append('\n');
                }
                break;
            } else if (c == '"') {
                if (field.isEmpty() && !quotedClosed) {
                    inQuotes = true;
                } else if (row.problem == null) {
                    row.problem = "Broken quoting: unexpected quote inside a value";
                }
            } else {
                if (quotedClosed && row.problem == null && !Character.isWhitespace(c)) {
                    row.problem = "Broken quoting: text after a closing quote";
                }
                field.append(c);
            }
        }
        row.fields.add(field.toString());
        row.raw = stripLineEnd(raw);
        return row;
    }

    private static String stripLineEnd(StringBuilder sb) {
        int end = sb.length();
        while (end > 0 && (sb.charAt(end - 1) == '\n' || sb.charAt(end - 1) == '\r')) {
            end--;
        }
        return sb.substring(0, end);
    }

    private int peek() {
        if (!fill()) {
            return -1;
        }
        return buf[pos];
    }

    private boolean fill() {
        if (pos < len) {
            return true;
        }
        if (eof) {
            return false;
        }
        try {
            len = reader.read(buf, 0, buf.length);
        } catch (CharacterCodingException e) {
            throw new EncodingException("invalid byte sequence near row " + (rowNum + 1), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        pos = 0;
        if (len <= 0) {
            eof = true;
            len = 0;
            return false;
        }
        return true;
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }
}
