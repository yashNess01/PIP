package com.company.catalogsync.enums;

/** Physical format of a run's input. */
public enum InputFormat {
    CSV(".csv"), NDJSON(".ndjson");

    private final String extension;

    InputFormat(String extension) {
        this.extension = extension;
    }

    public String extension() {
        return extension;
    }

    public static InputFormat fromLocation(String location) {
        return location != null && location.endsWith(NDJSON.extension) ? NDJSON : CSV;
    }
}
