package com.company.catalogsync.it;

import com.company.catalogsync.repository.IngestedFileRepository;
import com.company.catalogsync.repository.StagingRecordRepository;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End to end against a real, locally installed MySQL (no Docker, no Testcontainers). Run
 * scripts/local/create-database.sql once, which provisions the catalog_sync_it schema and the catalog/catalog
 * user this test connects with by default; override with IT_DB_URL / IT_DB_USER / IT_DB_PASSWORD if needed.
 * The test database is cleaned and migrated first on every run. The SQL files run through Flyway, the seed
 * gives partners and API keys, and every call goes through the security chain and the Spring Integration flow.
 * The scenario is ordered because a FULL feed changes the partner's active catalogue.
 */
@SpringBootTest(properties = {"catalog-sync.scheduling.enabled=false", "spring.mail.host=127.0.0.1", "spring.mail.port=1"})
@AutoConfigureMockMvc
@ActiveProfiles("local-fs")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class IngestionEndToEndIT {

    static Path storage;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) throws Exception {
        r.add("spring.datasource.url", () -> envOr("IT_DB_URL",
                "jdbc:mysql://localhost:3306/catalog_sync_it?allowPublicKeyRetrieval=true&useSSL=false"));
        r.add("spring.datasource.username", () -> envOr("IT_DB_USER", "catalog"));
        r.add("spring.datasource.password", () -> envOr("IT_DB_PASSWORD", "catalog"));
        r.add("spring.flyway.clean-disabled", () -> "false");
        r.add("catalog-sync.notifications.email-delivery", () -> "LOG");   // never send real mail from tests
        r.add("it.clean-database", () -> "true");
        storage = Files.createTempDirectory("cs-it");
        r.add("catalog-sync.storage.root", () -> storage.resolve("storage").toString());
        r.add("catalog-sync.folder.root", () -> storage.resolve("inbound").toString());
    }

    private static final String HEADER = "gtin,partner_sku,product_name,brand,category,description,mrp,price,currency,"
            + "gst_rate,hsn_code,unit_of_measure,net_quantity,image_url,status,launch_date,discontinue_date";
    private static final String PARTNER = "local-ambient-key";
    private static final String VIEWER = "local-viewer-key";
    private static final String OPERATOR = "local-operator-key";
    private static final String ADMIN = "local-admin-key";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static String firstRunId;
    static String firstExport;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired IngestedFileRepository ingestedFiles;
    @Autowired StagingRecordRepository staging;
    @Autowired com.company.catalogsync.service.ApiClientService apiClients;
    @Autowired com.company.catalogsync.service.HousekeepingService housekeeping;

    private static String envOr(String name, String fallback) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? fallback : v;
    }

    /** External database only: start from an empty schema so the ordered scenario is repeatable. */
    @TestConfiguration
    static class CleanDatabase {
        @Bean
        @ConditionalOnProperty(name = "it.clean-database", havingValue = "true")
        FlywayMigrationStrategy cleanThenMigrate() {
            return flyway -> {
                flyway.clean();
                flyway.migrate();
            };
        }
    }

    // ---------------------------------------------------------------- scenario

    @Test
    @Order(1)
    void uploadLoadsValidRowsAndRejectsBadOnes() throws Exception {
        List<String> rows = goodRows(0, 8, "1799.00");
        rows.add(row("901234567899", "AMB-BAD-1", "999.00", "899.00"));            // bad check digit
        rows.add(row(gtin("90123456200"), "AMB-BAD-2", "999.00", "1299.00"));      // price > MRP
        JsonNode run = uploadAndWait(PARTNER, csv(rows), "");

        firstRunId = run.get("runId").asString();
        assertThat(run.get("status").asString()).isEqualTo("COMPLETED_WITH_REJECTS");
        assertThat(run.at("/counts/inserted").asInt()).isEqualTo(8);
        assertThat(run.at("/counts/rejected").asInt()).isEqualTo(2);
        assertThat(activeProducts()).isEqualTo(8);
        // every table has an entity: the file hash and the 8 staged rows are readable through JPA too
        Long runDbId = jdbc.queryForObject("SELECT id FROM sync_run WHERE run_uuid = ?", Long.class, firstRunId);
        assertThat(ingestedFiles.findByRunId(runDbId)).hasSize(1);
        assertThat(staging.countByIdRunId(runDbId)).isEqualTo(8);

        MvcResult started = mvc.perform(get("/api/v1/runs/" + firstRunId + "/rejects/export").header("X-API-Key", PARTNER))
                .andReturn();   // the export streams, so it completes as an async dispatch
        String export = mvc.perform(asyncDispatch(started)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        // one line per rejected row: the partner's columns, then what is wrong and how to fix it
        assertThat(export.lines().findFirst().orElseThrow()).startsWith("\uFEFFrow_number,reject_ref,gtin,partner_sku,")
                .endsWith(",error_description,how_to_fix");
        assertThat(export.lines()).hasSize(3);
        assertThat(export).contains("R-GTIN-CHECKDIGIT").contains("R-PRICE-ABOVE-MRP").contains("AMB-BAD-1").contains("AMB-BAD-2");
        firstExport = export;
    }

    @Test
    @Order(2)
    void sameFileAgainIsRefusedAsDuplicate() throws Exception {
        List<String> rows = goodRows(0, 8, "1799.00");
        rows.add(row("901234567899", "AMB-BAD-1", "999.00", "899.00"));
        rows.add(row(gtin("90123456200"), "AMB-BAD-2", "999.00", "1299.00"));
        mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(csv(rows)))
                        .param("partnerCode", "AMBIENT").header("X-API-Key", PARTNER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_FILE"));
    }

    @Test
    @Order(3)
    void dryRunReportsWithoutWriting() throws Exception {
        List<String> rows = goodRows(0, 8, "1.00");
        rows.add(row("12345", "AMB-X", "10.00", "5.00"));
        MvcResult res = mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(csv(rows)))
                        .param("partnerCode", "AMBIENT").param("mode", "validate").header("X-API-Key", PARTNER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.counts.rejected").value(1))
                .andExpect(jsonPath("$.summary").isNotEmpty())
                .andExpect(jsonPath("$.links").doesNotExist())
                .andReturn();
        assertThat(res.getResponse().getContentAsString()).contains("R-GTIN-FORMAT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product WHERE price = 1.00", Integer.class)).isZero();
    }

    @Test
    @Order(4)
    void resubmitLoadsFixedRowsAndResolvesTheRejects() throws Exception {
        List<String> refs = jdbc.queryForList(
                "SELECT r.reject_ref FROM rejected_record r JOIN sync_run s ON s.id = r.run_id "
                        + "WHERE s.run_uuid = ? ORDER BY r.row_num", String.class, firstRunId);
        assertThat(refs).hasSize(2);
        // the partner corrects the values in the exported file (the one the summary email attaches) and uploads it as it is
        String body = firstExport.replace("901234567899", gtin("90123456300")).replace(",999.00,1299.00,", ",999.00,899.00,");
        assertThat(body).contains(refs.get(0)).contains(refs.get(1)).contains("error_description");
        JsonNode run = uploadAndWait(PARTNER, body, firstRunId);
        assertThat(run.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(run.get("trigger").asString()).isEqualTo("RESUBMIT");
        assertThat(run.at("/counts/inserted").asInt()).isEqualTo(2);
        assertThat(run.at("/counts/deactivated").asInt()).isZero();

        JsonNode parent = getRun(firstRunId);
        assertThat(parent.at("/rejectResolution/resolved").asInt()).isEqualTo(2);
        assertThat(activeProducts()).isEqualTo(10);
    }

    @Test
    @Order(5)
    void priceChangeUpdatesOneProductAndWritesHistory() throws Exception {
        List<String> rows = goodRows(0, 8, "1799.00");
        rows.set(0, row(gtin("90123456100"), "AMB-000", "1999.00", "1499.00"));
        rows.add(row(gtin("90123456300"), "AMB-BAD-1", "999.00", "899.00"));
        rows.add(row(gtin("90123456200"), "AMB-BAD-2", "999.00", "899.00"));
        JsonNode run = uploadAndWait(PARTNER, csv(rows), "");
        assertThat(run.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(run.at("/counts/updated").asInt()).isEqualTo(1);
        assertThat(run.at("/counts/unchanged").asInt()).isEqualTo(9);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM product_price_history WHERE new_price = 1499.00", Integer.class))
                .isEqualTo(1);
        String productId = jdbc.queryForObject("SELECT public_id FROM product WHERE partner_sku = 'AMB-000'", String.class);
        mvc.perform(get("/api/v1/products/" + productId + "/price-history").header("X-API-Key", PARTNER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.content[0].newPrice").value(1499.00));
    }

    @Test
    @Order(6)
    void tooManyRejectsReturnTheFileToTheUploader() throws Exception {
        List<String> rows = goodRows(0, 6, "1799.00");
        for (int i = 0; i < 4; i++) {
            rows.add(row("1234" + i, "AMB-Q-" + i, "10.00", "5.00"));
        }
        for (int attempt = 0; attempt < 2; attempt++) {   // nothing was loaded, so the same file is not a duplicate
            mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(csv(rows))).param("partnerCode", "AMBIENT")
                            .header("X-API-Key", PARTNER))
                    .andExpect(status().is(422))
                    .andExpect(jsonPath("$.code").value("TOO_MANY_REJECTS"))
                    .andExpect(jsonPath("$.report.status").value("REJECTED_FILE"))
                    .andExpect(jsonPath("$.report.links").doesNotExist())
                    .andExpect(jsonPath("$.report.rejects[0].rowNumber").value(8))
                    .andExpect(jsonPath("$.report.rejects[0].howToFix").isNotEmpty());
        }
        assertThat(activeProducts()).isEqualTo(10);   // nothing promoted
    }

    @Test
    @Order(7)
    void truncatedFullFeedTripsTheDeactivationGuard() throws Exception {
        JsonNode run = uploadAndWait(PARTNER, csv(goodRows(0, 3, "1799.00")), "");
        assertThat(run.get("status").asString()).isEqualTo("QUARANTINED");
        assertThat(run.get("errorCode").asString()).isEqualTo("F-DEACT-GUARD");
        assertThat(activeProducts()).isEqualTo(10);
    }

    @Test
    @Order(8)
    void cleanupKeepsQuarantinedRowsAndApproveNeedsThem() throws Exception {
        String uuid = jdbc.queryForObject("SELECT run_uuid FROM sync_run WHERE status = 'QUARANTINED' ORDER BY id DESC LIMIT 1", String.class);
        Long quarantined = jdbc.queryForObject("SELECT id FROM sync_run WHERE run_uuid = ?", Long.class, uuid);
        Long finished = jdbc.queryForObject("SELECT id FROM sync_run WHERE run_uuid = ?", Long.class, firstRunId);
        List<java.util.Map<String, Object>> startedAt = jdbc.queryForList(
                "SELECT id, started_at FROM sync_run WHERE id IN (?, ?)", quarantined, finished);
        jdbc.update("UPDATE sync_run SET started_at = started_at - INTERVAL 8 DAY WHERE id IN (?, ?)", quarantined, finished);
        try {
            housekeeping.purgeStaging();
        } finally {
            startedAt.forEach(r -> jdbc.update("UPDATE sync_run SET started_at = ? WHERE id = ?", r.get("started_at"), r.get("id")));
        }
        assertThat(staging.countByIdRunId(finished)).isZero();
        assertThat(staging.countByIdRunId(quarantined)).isEqualTo(3);

        // rows lost some other way: approve is refused and no product is switched off
        jdbc.update("DELETE FROM staging_record WHERE run_id = ?", quarantined);
        mvc.perform(post("/api/v1/runs/" + uuid + "/approve").header("X-API-Key", ADMIN)).andExpect(status().isConflict());
        assertThat(getRun(uuid).get("status").asString()).isEqualTo("QUARANTINED");
        assertThat(activeProducts()).isEqualTo(10);
    }

    @Test
    @Order(9)
    void uploaderSeesWhichProductsWouldBeSwitchedOffAndCancelsOrConfirms() throws Exception {
        // 7 of 10 products: 30% would be switched off, above the 20% guard and below uploads.confirm-max-pct
        List<String> rows = goodRows(0, 7, "1799.00");
        String first = JSON.readTree(mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(csv(rows)))
                                .param("partnerCode", "AMBIENT").header("X-API-Key", PARTNER))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.result").value("CONFIRMATION_REQUIRED"))
                        .andExpect(jsonPath("$.links").doesNotExist())
                        .andExpect(jsonPath("$.deactivations.total").value(3))
                        .andExpect(jsonPath("$.deactivations.decidedBy").value("UPLOADER"))
                        .andExpect(jsonPath("$.deactivations.products[0].partnerSku").value("AMB-007"))
                        .andExpect(jsonPath("$.deactivations.products[0].reason").value("NOT_IN_FILE"))
                        .andReturn().getResponse().getContentAsString()).get("runId").asString();
        assertThat(activeProducts()).isEqualTo(10);
        mvc.perform(get("/api/v1/runs/" + first + "/deactivations").header("X-API-Key", PARTNER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(post("/api/v1/runs/" + first + "/confirm").header("X-API-Key", OPERATOR))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("NOT_YOUR_UPLOAD"));
        mvc.perform(post("/api/v1/runs/" + first + "/cancel").header("X-API-Key", PARTNER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("CANCELLED"));

        String second = uploadAndWait(PARTNER, csv(rows), "").get("runId").asString();   // cancelled, so not a duplicate
        mvc.perform(post("/api/v1/runs/" + second + "/confirm").header("X-API-Key", PARTNER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("LOADED"))
                .andExpect(jsonPath("$.counts.deactivated").value(3));
        assertThat(activeProducts()).isEqualTo(7);
    }

    // ---------------------------------------------------------------- security

    @Test
    @Order(10)
    void securityMatrix() throws Exception {
        mvc.perform(get("/api/v1/runs")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/runs").header("X-API-Key", "not-a-key")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/runs").header("X-API-Key", VIEWER)).andExpect(status().isOk());
        mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(csv(goodRows(0, 1, "1.00"))))
                .param("partnerCode", "AMBIENT").header("X-API-Key", VIEWER)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/api-clients").header("X-API-Key", OPERATOR)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/api-clients").header("X-API-Key", ADMIN)).andExpect(status().isOk());
        // a partner key sees only its own partner
        mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(csv(goodRows(0, 1, "1.00"))))
                .param("partnerCode", "STABILO").header("X-API-Key", PARTNER)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/partners").header("X-API-Key", PARTNER)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reason-codes").header("X-API-Key", PARTNER)).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        // built-in JWT issuer: API key in, Bearer token out, roles carried over
        String body = mvc.perform(post("/api/v1/auth/token").contentType("application/json").content("{\"apiKey\":\"" + VIEWER + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String jwt = JSON.readTree(body).get("access_token").asString();
        mvc.perform(get("/api/v1/runs").header("Authorization", "Bearer " + jwt)).andExpect(status().isOk());
        mvc.perform(post("/api/v1/runs").header("Authorization", "Bearer " + jwt).contentType("application/json")
                .content("{\"partnerCode\":\"AMBIENT\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/runs").header("Authorization", "Bearer " + jwt + "x")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/token").contentType("application/json").content("{\"apiKey\":\"wrong\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @Order(11)
    void dryRunShowsCurrencyAndDateRejects() throws Exception {
        String body = HEADER + "\n"
                + row(gtin("90123456901"), "AMB-D1", "999.00", "899.00") + ",2026-04-01,2027-03-31\n"   // valid
                + row(gtin("90123456902"), "AMB-D2", "999.00", "899.00").replace(",INR,", ",USD,") + ",,\n"
                + row(gtin("90123456903"), "AMB-D3", "999.00", "899.00").replace(",INR,", ",RS,") + ",,\n"
                + row(gtin("90123456904"), "AMB-D4", "999.00", "899.00") + ",2026-02-30,\n"
                + row(gtin("90123456905"), "AMB-D5", "999.00", "899.00") + ",1999-12-31,\n"
                + row(gtin("90123456906"), "AMB-D6", "999.00", "899.00") + ",2026-06-01,2026-05-01\n";
        MvcResult res = mvc.perform(multipart("/api/v1/ingestions/uploads").file(file(body))
                        .param("partnerCode", "AMBIENT").param("mode", "validate").header("X-API-Key", PARTNER))
                .andExpect(status().isOk()).andReturn();
        String runId = JSON.readTree(res.getResponse().getContentAsString()).get("runId").asString();
        List<String> codes = jdbc.queryForList("""
                SELECT CAST(rr.reasons AS CHAR) FROM rejected_record rr JOIN sync_run r ON r.id = rr.run_id
                WHERE r.run_uuid = ? ORDER BY rr.row_num""", String.class, runId);
        assertThat(codes).hasSize(5);
        assertThat(String.join(" ", codes)).contains("R-CURRENCY", "R-DATE-FORMAT", "R-DATE-RANGE", "R-DATE-ORDER");
    }

    @Test
    @Order(12)
    void sharedFolderLoadsGoodRowsAndMovesTheFileToProcessed() throws Exception {
        Path dir = storage.resolve("inbound").resolve("PAPERCO");
        if (!Files.exists(dir)) {
            mvc.perform(post("/api/v1/runs").header("X-API-Key", OPERATOR).contentType("application/json").content("{\"partnerCode\":\"PAPERCO\"}"))
                    .andExpect(status().is(422)).andExpect(jsonPath("$.code").value("FOLDER_NOT_FOUND"));
        }
        Files.createDirectories(dir);
        Path feed = dir.resolve("paperco_with_rejects.csv");
        Files.writeString(feed, """
                %s
                901000000017,PC-NB-A5,Notebook A5 ruled,PaperCo,STAT-PAP,,120.00,99.50,INR,,,,,,,,
                901000000024,PC-NB-A4,Notebook A4 ruled,PaperCo,STAT-PAP,,1299.00,1199.00,INR,,,,,,,,
                901000000048,PC-PEN-BL,Ball pen blue,PaperCo,STAT-PEN,,20.00,18.00,INR,,,,,,,,
                901000000055,PC-PEN-RD,Ball pen red,PaperCo,STAT-PEN,,20.00,18.00,INR,,,,,,,,
                901000000031,PC-PAD,Sticky pad,PaperCo,STAT-XYZ,,40.00,35.00,INR,,,,,,,,
                """.formatted(HEADER));   // 1 of 5 rejected = 20%, under the 25% threshold
        // just written: not stable yet, so nothing starts and the answer says why
        mvc.perform(post("/api/v1/runs").header("X-API-Key", OPERATOR).contentType("application/json").content("{\"partnerCode\":\"PAPERCO\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NO_FILES"))
                .andExpect(jsonPath("$.files").isEmpty())
                .andExpect(jsonPath("$.skipped[0].file").value("paperco_with_rejects.csv"));
        stable(feed);
        long modified = feed.toFile().lastModified();
        byte[] content = Files.readAllBytes(feed);
        JsonNode run = triggerAndWait("PAPERCO");
        assertThat(run.get("status").asString()).isEqualTo("COMPLETED_WITH_REJECTS");
        assertThat(run.at("/counts/inserted").asInt()).isEqualTo(4);
        assertThat(run.at("/counts/rejected").asInt()).isEqualTo(1);
        assertThat(run.get("source").asString()).isEqualTo("FOLDER");
        assertThat(Files.exists(feed)).isFalse();
        try (var s = Files.list(dir.resolve("processed"))) {
            assertThat(s.map(f -> f.getFileName().toString())).anyMatch(n -> n.endsWith("_paperco_with_rejects.csv"));
        }

        // the same file copied in again (same name and modified time) was taken before
        Files.write(feed, content);
        assertThat(feed.toFile().setLastModified(modified)).isTrue();
        mvc.perform(post("/api/v1/runs").header("X-API-Key", OPERATOR).contentType("application/json").content("{\"partnerCode\":\"PAPERCO\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("NO_FILES"))
                .andExpect(jsonPath("$.skipped[0].reason").value("Already picked up before and not changed since"));
        Files.delete(feed);
    }

    @Test
    @Order(13)
    void sharedFolderRefusesAHeaderThatIsNotTheTemplateAndMovesTheFileToError() throws Exception {
        Path dir = storage.resolve("inbound").resolve("PAPERCO");
        Path feed = dir.resolve("paperco_bad_header.csv");
        // the partner's own column names: no per-partner mapping, so the whole file is refused
        Files.writeString(feed, "EAN,Item Code,Description,Brand,Category,MRP,Price\n901000000048,PC-X,Thing,PaperCo,STAT-PEN,20.00,18.00\n");
        stable(feed);
        JsonNode run = triggerAndWait("PAPERCO");
        assertThat(run.get("status").asString()).isEqualTo("REJECTED_FILE");
        assertThat(run.get("errorCode").asString()).isEqualTo("F-HEADER");
        assertThat(Files.exists(feed)).isFalse();
        try (var s = Files.list(dir.resolve("error"))) {
            assertThat(s.map(f -> f.getFileName().toString())).anyMatch(n -> n.endsWith("_paperco_bad_header.csv"));
        }
    }

    @Test
    @Order(14)
    void sameGtinIsAllowedForAnotherPartnerBecauseGtinsAreUniquePerPartner() throws Exception {
        Path dir = storage.resolve("inbound").resolve("PAPERCO");
        Path feed = dir.resolve("paperco_shared_gtin.csv");
        String ambientGtin = gtin("90123456100");   // AMB-000, loaded by AMBIENT in the first test
        Files.writeString(feed, """
                %s
                901000000017,PC-NB-A5,Notebook A5 ruled,PaperCo,STAT-PAP,,120.00,99.50,INR,,,,,,,,
                901000000024,PC-NB-A4,Notebook A4 ruled,PaperCo,STAT-PAP,,1299.00,1199.00,INR,,,,,,,,
                901000000048,PC-PEN-BL,Ball pen blue,PaperCo,STAT-PEN,,20.00,18.00,INR,,,,,,,,
                901000000055,PC-PEN-RD,Ball pen red,PaperCo,STAT-PEN,,20.00,18.00,INR,,,,,,,,
                %s,PC-SPK,Ambient speaker (resold),PaperCo,STAT-PEN,,20.00,18.00,INR,,,,,,,,
                """.formatted(HEADER, ambientGtin));
        stable(feed);
        JsonNode run = triggerAndWait("PAPERCO");
        assertThat(run.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(run.at("/counts/rejected").asInt()).isZero();
        assertThat(run.at("/counts/inserted").asInt()).isEqualTo(1);
        assertThat(jdbc.queryForList("""
                SELECT pa.code FROM product p JOIN partner pa ON pa.id = p.partner_id WHERE p.gtin = ? ORDER BY pa.code""",
                String.class, ambientGtin)).containsExactly("AMBIENT", "PAPERCO");
    }

    @Test
    @Order(15)
    void adminOnboardsAFolderPartnerThroughTheApiAndItsFirstFileLoads() throws Exception {
        String body = """
                {"code":"NEWCO","name":"New Co Stationery","feedType":"FULL","sourceType":"FOLDER",
                 "contacts":[{"name":"Data team","email":"data@newco.example"}]}""";
        mvc.perform(post("/api/v1/partners").header("X-API-Key", OPERATOR).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/partners").header("X-API-Key", ADMIN).contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/v1/partners/NEWCO"))
                .andExpect(jsonPath("$.apiAuthType").value("NONE"))
                .andExpect(jsonPath("$.rejectThresholdPct").value(25));
        mvc.perform(post("/api/v1/partners").header("X-API-Key", ADMIN).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/partners").header("X-API-Key", ADMIN).contentType("application/json")
                        .content(body.replace("\"NEWCO\"", "\"newco\"")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/partners").header("X-API-Key", ADMIN).contentType("application/json")
                        .content(body.replace("\"NEWCO\"", "\"NEWCO2\"").replace("\"FOLDER\"", "\"UPLOAD\",\"apiBaseUrl\":\"https://x.example\"")))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM partner_contact c JOIN partner p ON p.id = c.partner_id "
                + "WHERE p.code = 'NEWCO'", Integer.class)).isEqualTo(1);

        Path dir = storage.resolve("inbound").resolve("NEWCO");
        assertThat(Files.isDirectory(dir)).isTrue();   // created by the API
        Path feed = dir.resolve("newco_first.csv");
        Files.writeString(feed, """
                %s
                901000000062,NC-PEN-1,Gel pen black,New Co,STAT-PEN,,30.00,25.00,INR,,,,,,,,
                """.formatted(HEADER));
        stable(feed);
        JsonNode run = triggerAndWait("NEWCO");
        assertThat(run.get("status").asString()).isEqualTo("SUCCEEDED");
        assertThat(run.at("/counts/inserted").asInt()).isEqualTo(1);
    }

    @Test
    @Order(16)
    void afterARotationThePreviousKeyWorksUntilItsGracePeriodEndsAndIsThenRefused() throws Exception {
        MvcResult created = mvc.perform(post("/api/v1/api-clients").header("X-API-Key", ADMIN).contentType("application/json")
                        .content("{\"clientId\":\"rotation-viewer\",\"role\":\"VIEWER\"}"))
                .andExpect(status().is2xxSuccessful()).andReturn();
        String oldKey = JSON.readTree(created.getResponse().getContentAsString()).get("apiKey").asString();
        MvcResult rotated = mvc.perform(post("/api/v1/api-clients/rotation-viewer/rotate").header("X-API-Key", ADMIN))
                .andExpect(status().isOk()).andReturn();
        JsonNode r = JSON.readTree(rotated.getResponse().getContentAsString());
        String newKey = r.get("apiKey").asString();
        Instant previousExpires = Instant.parse(r.get("previousKeyExpiresAt").asString());
        assertThat(previousExpires).isBetween(Instant.now().plus(Duration.ofDays(7)).minusSeconds(60), Instant.now().plus(Duration.ofDays(7)));

        // during the grace period both keys work
        mvc.perform(get("/api/v1/runs").header("X-API-Key", oldKey)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/runs").header("X-API-Key", newKey)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/api-clients").header("X-API-Key", ADMIN))
                .andExpect(jsonPath("$[?(@.clientId == 'rotation-viewer')].previousKeyExpiresAt").isNotEmpty());

        // grace over: the previous key is refused for API calls and for tokens; the new key keeps working
        jdbc.update("UPDATE api_client SET secondary_key_expires_at = '2000-01-01 00:00:00' WHERE client_id = 'rotation-viewer'");
        mvc.perform(get("/api/v1/runs").header("X-API-Key", oldKey))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("replaced by a key rotation")));
        mvc.perform(post("/api/v1/auth/token").contentType("application/json").content("{\"apiKey\":\"" + oldKey + "\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/runs").header("X-API-Key", newKey)).andExpect(status().isOk());

        // the hourly cleanup removes the expired hash
        assertThat(apiClients.clearExpiredPreviousKeys()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM api_client WHERE client_id = 'rotation-viewer' "
                + "AND secondary_key_hash IS NULL AND secondary_key_expires_at IS NULL", Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/v1/runs").header("X-API-Key", oldKey)).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- helpers

    /** The folder source only takes files unchanged for stable-for (10 s); age the file instead of waiting. */
    private static void stable(Path file) {
        assertThat(file.toFile().setLastModified(System.currentTimeMillis() - 60_000)).isTrue();
    }

    /** POST /runs for a folder partner, then waits for the newest run of that partner to finish. */
    private JsonNode triggerAndWait(String partner) throws Exception {
        String before = latestRunId(partner);
        mvc.perform(post("/api/v1/runs").header("X-API-Key", OPERATOR).contentType("application/json")
                .content("{\"partnerCode\":\"" + partner + "\"}")).andExpect(status().isAccepted());
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            String latest = latestRunId(partner);
            if (latest != null && !latest.equals(before)) {
                JsonNode run = getRun(latest);
                if (!"IN_PROGRESS".equals(run.get("status").asString())) {
                    return run;
                }
            }
            Thread.sleep(200);
        }
        throw new AssertionError("No finished run for " + partner);
    }

    private String latestRunId(String partner) {
        List<String> ids = jdbc.queryForList("""
                SELECT r.run_uuid FROM sync_run r JOIN partner p ON p.id = r.partner_id
                WHERE p.code = ? ORDER BY r.id DESC LIMIT 1""", String.class, partner);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private JsonNode uploadAndWait(String key, String body, String resubmitOf) throws Exception {
        var req = multipart("/api/v1/ingestions/uploads").file(file(body)).param("partnerCode", "AMBIENT").header("X-API-Key", key);
        if (!resubmitOf.isEmpty()) {
            req.param("resubmitOf", resubmitOf);
        }
        MvcResult res = mvc.perform(req).andReturn();
        assertThat(res.getResponse().getStatus()).isIn(200, 422);   // uploads.sync-response: the answer is the result
        String runId = JSON.readTree(res.getResponse().getContentAsString()).get("runId").asString();
        Instant deadline = Instant.now().plus(Duration.ofSeconds(30));
        while (Instant.now().isBefore(deadline)) {
            JsonNode run = getRun(runId);
            if (!"IN_PROGRESS".equals(run.get("status").asString())) {
                return run;
            }
            Thread.sleep(200);
        }
        throw new AssertionError("Run " + runId + " did not finish");
    }

    private JsonNode getRun(String runId) throws Exception {
        return JSON.readTree(mvc.perform(get("/api/v1/runs/" + runId).header("X-API-Key", ADMIN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.links").doesNotExist()).andReturn().getResponse().getContentAsString());
    }

    private int activeProducts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM product p JOIN partner pa ON pa.id = p.partner_id "
                + "WHERE pa.code = 'AMBIENT' AND p.status = 'ACTIVE'", Integer.class);
    }

    private static MockMultipartFile file(String body) {
        return new MockMultipartFile("file", "ambient.csv", "text/csv", body.getBytes(StandardCharsets.UTF_8));
    }

    private static String csv(List<String> rows) {
        return HEADER + "\n" + String.join(",,\n", rows) + ",,\n";   // rows leave launch_date and discontinue_date blank
    }

    private static List<String> goodRows(int from, int to, String price) {
        List<String> rows = new ArrayList<>();
        for (int i = from; i < to; i++) {
            rows.add(row(gtin("90123456%03d".formatted(100 + i)), "AMB-%03d".formatted(i), "1999.00", price));
        }
        return rows;
    }

    private static String row(String gtin, String sku, String mrp, String price) {
        return String.join(",", gtin, sku, "Ambient " + sku, "Ambient", "ELEC-AUD", "Speaker", mrp, price, "INR",
                "18", "851822", "EA", "1", "https://cdn.ambient.example/" + sku + ".jpg", "ACTIVE");
    }

    /** Appends the GS1 check digit to 11 digits, giving a 12-digit GTIN. */
    static String gtin(String eleven) {
        int sum = 0;
        for (int i = 0; i < 11; i++) {
            sum += (eleven.charAt(i) - '0') * (i % 2 == 0 ? 3 : 1);
        }
        return eleven + (10 - sum % 10) % 10;
    }
}
