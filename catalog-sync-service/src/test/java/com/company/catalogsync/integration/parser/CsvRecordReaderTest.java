package com.company.catalogsync.integration.parser;

import com.company.catalogsync.model.RawRecord;

import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvRecordReaderTest {

    private static List<RawRecord> read(String csv) throws Exception {
        try (CsvRecordReader r = new CsvRecordReader(new StringReader(csv), 65_536)) {
            List<RawRecord> out = new ArrayList<>();
            while (r.hasNext()) {
                out.add(r.next());
            }
            return out;
        }
    }

    @Test
    void readsHeaderStripsBomAndKeepsRawText() throws Exception {
        try (CsvRecordReader r = new CsvRecordReader(new StringReader("﻿gtin, partner_sku\r\n123,A1\r\n"), 65_536)) {
            assertThat(r.header()).containsExactly("gtin", "partner_sku");
            RawRecord rec = r.next();
            assertThat(rec.values()).containsEntry("gtin", "123").containsEntry("partner_sku", "A1");
            assertThat(rec.rowNum()).isEqualTo(2);
            assertThat(rec.rawText()).isEqualTo("123,A1");
        }
    }

    @Test
    void handlesQuotedCommasEscapedQuotesAndNewlines() throws Exception {
        List<RawRecord> rows = read("a,b\n\"x, y\",\"say \"\"hi\"\"\"\n\"line1\nline2\",z\n");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).values()).containsEntry("a", "x, y").containsEntry("b", "say \"hi\"");
        assertThat(rows.get(1).values()).containsEntry("a", "line1\nline2");
        assertThat(rows.get(1).rowNum()).isEqualTo(3);
    }

    @Test
    void wrongColumnCountIsMalformedNotFatal() throws Exception {
        List<RawRecord> rows = read("a,b\n1,2,3\n4,5\n");
        assertThat(rows.get(0).isMalformed()).isTrue();
        assertThat(rows.get(0).malformedReason()).contains("3 columns");
        assertThat(rows.get(1).isMalformed()).isFalse();
    }

    @Test
    void skipsBlankLinesButKeepsFileRowNumbers() throws Exception {
        List<RawRecord> rows = read("a,b\n\n1,2\n");
        assertThat(rows).singleElement().extracting(RawRecord::rowNum).isEqualTo(3);
    }

    @Test
    void emptyInputHasNoHeaderAndNoRows() throws Exception {
        assertThat(read("")).isEmpty();
    }
}
