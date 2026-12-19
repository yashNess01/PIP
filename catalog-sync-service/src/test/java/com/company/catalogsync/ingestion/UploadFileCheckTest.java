package com.company.catalogsync.ingestion;

import com.company.catalogsync.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

class UploadFileCheckTest {

    private static final long MAX = 5L * 1024 * 1024;
    private static final byte[] CSV = "gtin,price\n901234567898,10\n".getBytes(StandardCharsets.UTF_8);

    @ParameterizedTest
    @ValueSource(strings = {"products.csv", "PRODUCTS.CSV", "my products.v2.csv", "products.csv "})
    void acceptsCsv(String name) {
        assertThatCode(() -> UploadFileCheck.check(file(name, CSV), MAX)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"report.docx", "products.xlsx", "products.csv.zip", "csv", "products", ""})
    void refusesOtherExtensions(String name) {
        BusinessException e = refused(name, CSV);
        assertThat(e.status()).isEqualTo(400);
        assertThat(e.code()).isEqualTo("INVALID_FILE_TYPE");
        assertThat(e.getMessage()).startsWith("Only .csv files are accepted").endsWith("(F-TYPE)");
    }

    @Test
    void refusesAWordFileRenamedToCsv() {
        BusinessException e = refused("report.csv", new byte[] {'P', 'K', 3, 4, 20, 0, 6, 0});
        assertThat(e.status()).isEqualTo(400);
        assertThat(e.code()).isEqualTo("INVALID_FILE_TYPE");
        assertThat(e.getMessage()).contains("Office file");
    }

    @Test
    void refusesBinaryContent() {
        assertThat(refused("photo.csv", new byte[] {'a', 0, 'b'}).code()).isEqualTo("INVALID_FILE_TYPE");
    }

    @Test
    void refusesAnEmptyFile() {
        BusinessException e = refused("products.csv", new byte[0]);
        assertThat(e.status()).isEqualTo(400);
        assertThat(e.code()).isEqualTo("EMPTY_FILE");
    }

    @Test
    void acceptsExactlyTheLimitAndRefusesOneByteMore() {
        assertThatCode(() -> UploadFileCheck.check(file("products.csv", text((int) MAX)), MAX)).doesNotThrowAnyException();
        BusinessException e = refused("products.csv", text((int) MAX + 1));
        assertThat(e.status()).isEqualTo(400);
        assertThat(e.code()).isEqualTo("FILE_TOO_LARGE");
        assertThat(e.getMessage()).isEqualTo("Only .csv files up to 5 MB are accepted (F-SIZE)");
    }

    private static BusinessException refused(String name, byte[] content) {
        return (BusinessException) catchThrowable(() -> UploadFileCheck.check(file(name, content), MAX));
    }

    private static MockMultipartFile file(String name, byte[] content) {
        return new MockMultipartFile("file", name, "text/csv", content);
    }

    private static byte[] text(int size) {
        byte[] b = new byte[size];
        java.util.Arrays.fill(b, (byte) 'a');
        return b;
    }
}
