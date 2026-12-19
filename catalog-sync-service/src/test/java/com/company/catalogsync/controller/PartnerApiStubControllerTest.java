package com.company.catalogsync.controller;

import com.company.catalogsync.secrets.SecretsProvider;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PartnerApiStubControllerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final SecretsProvider secrets = name -> "catalog-sync/partners/FRESHMART".equals(name)
            ? Optional.of("local-freshmart-key") : Optional.empty();
    private final PartnerApiStubController stub = new PartnerApiStubController(secrets, JSON, 0);

    @Test
    void servesPagesThenAnEmptyPage() throws Exception {
        assertThat(items(stub.products("FRESHMART", 0, "local-freshmart-key")).size()).isEqualTo(5);
        assertThat(items(stub.products("freshmart", 1, "local-freshmart-key")).size()).isEqualTo(1);
        assertThat(items(stub.products("FRESHMART", 2, "local-freshmart-key")).size()).isZero();
    }

    @Test
    void itemsUseTheTemplateFieldNames() throws Exception {
        JsonNode first = items(stub.products("FRESHMART", 0, "local-freshmart-key")).get(0);
        assertThat(first.has("gtin")).isTrue();
        assertThat(first.has("partner_sku")).isTrue();
        assertThat(first.has("ean")).isFalse();
    }

    @Test
    void wrongKeyIsRefused() throws Exception {
        assertThat(stub.products("FRESHMART", 0, "wrong").getStatusCode().value()).isEqualTo(401);
        assertThat(stub.products("FRESHMART", 0, null).getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void outageSimulationAnswersTheConfiguredStatus() throws Exception {
        PartnerApiStubController down = new PartnerApiStubController(secrets, JSON, 503);
        assertThat(down.products("FRESHMART", 0, "local-freshmart-key").getStatusCode().value()).isEqualTo(503);
    }

    @Test
    void unknownPartnerIsNotFound() throws Exception {
        assertThat(stub.products("NOBODY", 0, null).getStatusCode().value()).isEqualTo(404);
    }

    @SuppressWarnings("unchecked")
    private static JsonNode items(ResponseEntity<Object> res) {
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        return (JsonNode) ((Map<String, Object>) res.getBody()).get("items");
    }
}
