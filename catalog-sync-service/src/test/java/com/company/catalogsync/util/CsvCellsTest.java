package com.company.catalogsync.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CsvCellsTest {

    @Test
    void neutralisesFormulaInjection() {
        assertThat(CsvCells.cell("=HYPERLINK(\"x\")")).isEqualTo("\"'=HYPERLINK(\"\"x\"\")\"");
        assertThat(CsvCells.cell("+1+2")).isEqualTo("'+1+2");
        assertThat(CsvCells.cell("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        assertThat(CsvCells.cell("-cmd")).isEqualTo("'-cmd");
    }

    @Test
    void leavesNumbersAndPlainTextAlone() {
        assertThat(CsvCells.cell("-12.50")).isEqualTo("-12.50");
        assertThat(CsvCells.cell("Ambient TV")).isEqualTo("Ambient TV");
        assertThat(CsvCells.cell(null)).isEmpty();
    }

    @Test
    void quotesCellsWithSeparators() {
        assertThat(CsvCells.cell("a,b")).isEqualTo("\"a,b\"");
    }

    @Test
    void escapesEveryCellOfARawRow() {
        assertThat(CsvCells.escapeRawRow("123,=1+1,\"x, y\"")).isEqualTo("123,'=1+1,\"x, y\"");
    }
}
