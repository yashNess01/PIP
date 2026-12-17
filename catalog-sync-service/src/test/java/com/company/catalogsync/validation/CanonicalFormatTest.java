package com.company.catalogsync.validation;

import com.company.catalogsync.enums.CanonicalField;
import com.company.catalogsync.model.CanonicalRecord;
import com.company.catalogsync.model.RawRecord;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CanonicalFormatTest {

    private static List<String> template() {
        return new ArrayList<>(CanonicalField.templateColumns().stream().map(CanonicalField::header).toList());
    }

    @Test
    void templateHeaderIsAccepted() {
        assertThat(CanonicalFormat.checkHeader(template()).ok()).isTrue();
    }

    @Test
    void columnOrderDoesNotMatter() {
        List<String> header = template();
        Collections.reverse(header);
        assertThat(CanonicalFormat.checkHeader(header).ok()).isTrue();
    }

    @Test
    void rejectRefIsTheOnlyExtraColumnAllowed() {
        List<String> header = template();
        header.add(0, "reject_ref");
        assertThat(CanonicalFormat.checkHeader(header).ok()).isTrue();
    }

    @Test
    void theRejectedRowsFileIsAcceptedAsItIsOnlyOnAResubmit() {
        List<String> header = template();
        header.addAll(0, List.of("row_number", "reject_ref"));
        header.addAll(List.of("error_description", "how_to_fix"));
        assertThat(CanonicalFormat.checkHeader(header, true).ok()).isTrue();
        assertThat(CanonicalFormat.checkHeader(header).problems())
                .contains("column 'row_number' is not in the template", "column 'how_to_fix' is not in the template");
    }

    @Test
    void partnerOwnColumnNamesAreRefused() {
        CanonicalFormat.HeaderCheck check = CanonicalFormat.checkHeader(
                List.of("EAN", "Item Code", "Description", "Brand", "Category", "MRP", "Price"));
        assertThat(check.ok()).isFalse();
        assertThat(check.problems()).contains("column 'EAN' is not in the template", "template column 'gtin' is missing");
    }

    @Test
    void missingOptionalColumnIsRefused() {
        List<String> header = template();
        header.remove("discontinue_date");
        assertThat(CanonicalFormat.checkHeader(header).problems()).containsExactly("template column 'discontinue_date' is missing");
    }

    @Test
    void namesMustMatchExactly() {
        List<String> header = template();
        header.set(0, "GTIN");
        assertThat(CanonicalFormat.checkHeader(header).problems())
                .containsExactly("column 'GTIN' is not in the template", "template column 'gtin' is missing");
    }

    @Test
    void duplicateAndUnknownColumnsAreRefused() {
        List<String> header = template();
        header.add("price");
        header.add("colour");
        assertThat(CanonicalFormat.checkHeader(header).problems())
                .containsExactly("column 'price' appears more than once", "column 'colour' is not in the template");
    }

    @Test
    void apiItemFieldsOutsideTheTemplateAreReported() {
        assertThat(CanonicalFormat.unknownFields(List.of("gtin", "sku", "sellingPrice", "price"))).containsExactly("sku", "sellingPrice");
        assertThat(CanonicalFormat.unknownFields(List.of("gtin", "partner_sku", "price"))).isEmpty();
    }

    @Test
    void valuesAreTakenAsSentWithoutConversion() {
        Map<String, String> v = new LinkedHashMap<>();
        v.put("gtin", " 901234567898 ");
        v.put("price", "1.299,00");
        v.put("description", "");
        CanonicalRecord r = CanonicalFormat.toRecord(RawRecord.ok(2, v, "raw"));
        assertThat(r.get(CanonicalField.GTIN)).isEqualTo("901234567898");
        assertThat(r.get(CanonicalField.PRICE)).isEqualTo("1.299,00");   // no decimal-comma conversion: PriceRule rejects it
        assertThat(r.has(CanonicalField.DESCRIPTION)).isFalse();
    }
}
