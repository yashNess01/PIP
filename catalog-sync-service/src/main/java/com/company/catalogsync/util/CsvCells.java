package com.company.catalogsync.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * CSV writing helpers with formula-injection protection: a cell that starts with = + @ tab or CR, or
 * with - when it is not a number, is prefixed with a single quote so spreadsheets do not execute it.
 */
public final class CsvCells {

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");

    private CsvCells() {
    }

    public static String cell(String value) {
        if (value == null) {
            return "";
        }
        String v = neutralise(value);
        if (v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) {
            return '"' + v.replace("\"", "\"\"") + '"';
        }
        return v;
    }

    static String neutralise(String v) {
        if (v.isEmpty()) {
            return v;
        }
        char c = v.charAt(0);
        boolean risky = c == '=' || c == '+' || c == '@' || c == '\t' || c == '\r' || (c == '-' && !NUMBER.matcher(v).matches());
        return risky ? "'" + v : v;
    }

    /** Re-writes an original CSV row cell by cell with protection; an unparseable row becomes one cell. */
    public static String escapeRawRow(String raw) {
        List<String> fields = split(raw);
        if (fields == null) {
            return cell(raw);
        }
        StringBuilder sb = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(cell(fields.get(i)));
        }
        return sb.toString();
    }

    /** Splits one CSV record; null if the quoting is broken. */
    public static List<String> split(String raw) {
        List<String> out = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        boolean inQuotes = false;
        boolean closed = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < raw.length() && raw.charAt(i + 1) == '"') {
                        f.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                        closed = true;
                    }
                } else {
                    f.append(c);
                }
            } else if (c == ',') {
                out.add(f.toString());
                f.setLength(0);
                closed = false;
            } else if (c == '"' && f.isEmpty() && !closed) {
                inQuotes = true;
            } else if (c == '"' || closed) {
                return null;
            } else {
                f.append(c);
            }
        }
        if (inQuotes) {
            return null;
        }
        out.add(f.toString());
        return out;
    }
}
