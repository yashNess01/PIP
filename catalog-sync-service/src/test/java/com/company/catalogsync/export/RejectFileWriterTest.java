package com.company.catalogsync.export;

import com.company.catalogsync.entity.ReasonCodeEntity;
import com.company.catalogsync.entity.RejectedRecordEntity;
import com.company.catalogsync.entity.SyncRunEntity;
import com.company.catalogsync.repository.ReasonCodeRepository;
import com.company.catalogsync.repository.RejectedRecordRepository;
import com.company.catalogsync.storage.ObjectStorage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Rejected-rows file: one line per row, the partner's columns, then error_description and how_to_fix")
class RejectFileWriterTest {

    private static final String HEADER_17 = "row_number,reject_ref,gtin,partner_sku,product_name,brand,category,description,mrp,price,"
            + "currency,gst_rate,hsn_code,unit_of_measure,net_quantity,image_url,status,launch_date,discontinue_date,"
            + "error_description,how_to_fix";

    private final RejectedRecordRepository rejects = mock(RejectedRecordRepository.class);
    private final ReasonCodeRepository reasonCodes = mock(ReasonCodeRepository.class);
    private final ObjectStorage storage = mock(ObjectStorage.class);
    private final RejectFileWriter writer = new RejectFileWriter(rejects, reasonCodes, storage, JsonMapper.builder().build());

    @Test
    @SuppressWarnings("unchecked")
    void csvRunRowWiseWithAllProblemsAndFixesOfTheRow() throws Exception {
        List<ReasonCodeEntity> codes = List.of(code("R-REQUIRED", "Required value missing", "Fill in every required column"),
                code("R-GTIN-CHECKDIGIT", "GTIN check digit does not match", "Correct the GTIN; the last digit is wrong"));
        when(reasonCodes.findAll()).thenReturn(codes);
        // a partner's own column order, plus the info columns of an earlier rejected-rows file (a resubmit)
        String header = "row_number,reject_ref,brand,partner_sku,gtin,product_name,category,description,mrp,price,currency,gst_rate,"
                + "hsn_code,unit_of_measure,net_quantity,image_url,status,launch_date,discontinue_date,error_description,how_to_fix";
        SyncRunEntity run = run("raw/ZUDIO/r1_fixed.csv", "﻿" + header + "\r\n");
        List<RejectedRecordEntity> rows = List.of(
                reject(3, "ref-1", "4,old-ref,,Z1,905555000019,\"Tea, green\",HOME,,499.00,449.00,INR,18,392410,EA,1,,ACTIVE,,,old,old",
                        "[{\"code\":\"R-REQUIRED\",\"field\":\"brand\",\"message\":\"brand is required\"},"
                                + "{\"code\":\"R-GTIN-CHECKDIGIT\",\"field\":\"gtin\",\"message\":\"check digit should be 1\"}]"),
                reject(5, "ref-2", "\"broken", "[]"));
        when(rejects.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(rows));

        List<String> lines = new String(writer.toBytes(run), StandardCharsets.UTF_8).lines().toList();

        assertThat(lines.get(0)).isEqualTo("﻿" + HEADER_17);
        assertThat(lines.get(1)).isEqualTo("3,ref-1,905555000019,Z1,\"Tea, green\",,HOME,,499.00,449.00,INR,18,392410,EA,1,,ACTIVE,,,"
                + "brand: Required value missing - brand is required [R-REQUIRED]; "
                + "gtin: GTIN check digit does not match - check digit should be 1 [R-GTIN-CHECKDIGIT],"
                + "1) Fill in every required column 2) Correct the GTIN; the last digit is wrong");
        // a row that cannot be split keeps its reject: empty columns, the row as sent in the description
        assertThat(lines.get(2)).startsWith("5,ref-2,,,").contains("could not be split into columns, as sent: \"\"broken");
    }

    @Test
    @SuppressWarnings("unchecked")
    void apiRunTakesTheValuesFromTheJsonItem() {
        when(reasonCodes.findAll()).thenReturn(List.of());
        SyncRunEntity run = run("raw/FRESHMART/r2.ndjson", "{}\n");
        List<RejectedRecordEntity> rows = List.of(reject(1, "ref-9",
                "{\"gtin\":\"901725180019\",\"partner_sku\":\"FM-1\",\"price\":12.5,\"brand\":null}",
                "[{\"code\":\"R-PRICE-FORMAT\",\"field\":\"price\"}]"));
        when(rejects.findAll(any(Specification.class), any(Pageable.class))).thenReturn(new PageImpl<>(rows));

        List<String> lines = new String(writer.toBytes(run), StandardCharsets.UTF_8).lines().toList();

        assertThat(lines.get(1)).startsWith("1,ref-9,901725180019,FM-1,,,,,,12.5,").endsWith(",price: R-PRICE-FORMAT [R-PRICE-FORMAT],");
    }

    private SyncRunEntity run(String location, String content) {
        try {
            SyncRunEntity run = new SyncRunEntity();
            run.setId(9L);
            run.setRawLocation(location);
            when(storage.open(location)).thenAnswer(i -> new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
            return run;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static ReasonCodeEntity code(String code, String description, String action) {
        ReasonCodeEntity rc = mock(ReasonCodeEntity.class);
        when(rc.getCode()).thenReturn(code);
        when(rc.getDescription()).thenReturn(description);
        when(rc.getPartnerAction()).thenReturn(action);
        return rc;
    }

    private static RejectedRecordEntity reject(int row, String ref, String raw, String reasons) {
        RejectedRecordEntity r = mock(RejectedRecordEntity.class);
        when(r.getRowNum()).thenReturn(row);
        when(r.getRejectRef()).thenReturn(ref);
        when(r.getRawRecord()).thenReturn(raw);
        when(r.getReasons()).thenReturn(reasons);
        when(r.getPrimaryReasonCode()).thenReturn("R-REQUIRED");
        return r;
    }
}
