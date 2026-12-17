package com.company.catalogsync.integration.parser;

import com.company.catalogsync.enums.InputFormat;
import com.company.catalogsync.model.RawRecord;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;

/** Streaming readers for the supported input formats. */
public interface RecordReaderFactory {

    RecordReader open(Path file, InputFormat format, int maxRowBytes) throws IOException;

    interface RecordReader extends Iterator<RawRecord>, Closeable {
        /** Header columns (CSV) or empty when the format has no header (NDJSON). */
        List<String> header();
    }

}
