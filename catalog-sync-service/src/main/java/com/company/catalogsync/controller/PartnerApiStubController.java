package com.company.catalogsync.controller;

import com.company.catalogsync.secrets.SecretsProvider;

import io.swagger.v3.oas.annotations.Hidden;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Local stand-in for a partner's product API, so the API channel can be demonstrated on a laptop without
 * Docker or WireMock. Only exists when {@code catalog-sync.partner-api-stub.enabled=true} (profiles local-fs and
 * aws-dev); never on AWS.
 *
 * <p>Serves {@code GET /stub/partners/{code}/products?page=N} from {@code classpath:stub/partner-api/{code}.json}
 * ({@code {"pages": [[item, ...], ...]}}); a page past the last one is empty, which ends the pull. The
 * {@code X-API-Key} header must match the partner's secret ({@code catalog-sync/partners/{CODE}}), so the secrets
 * path is exercised exactly as with a real partner. Items use the canonical template field names.
 *
 * <p>Partner outage demo: set {@code catalog-sync.partner-api-stub.fail-status} (env {@code PARTNER_API_STUB_FAIL_STATUS})
 * to an HTTP status such as 503 and every call answers with it, so retries, the FAILED run and the alert can be shown.
 */
@RestController
@Hidden
@Slf4j
@ConditionalOnProperty(name = "catalog-sync.partner-api-stub.enabled", havingValue = "true")
public class PartnerApiStubController {

    public static final String PATH = "/stub/partners";

    private final SecretsProvider secrets;
    private final JsonMapper json;
    private final int failStatus;

    public PartnerApiStubController(SecretsProvider secrets, JsonMapper json,
                                    @Value("${catalog-sync.partner-api-stub.fail-status:0}") int failStatus) {
        this.secrets = secrets;
        this.json = json;
        this.failStatus = failStatus;
    }

    @GetMapping(path = PATH + "/{code}/products", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> products(@PathVariable String code, @RequestParam(defaultValue = "0") int page,
                                           @RequestHeader(name = "X-API-Key", required = false) String apiKey) throws IOException {
        String partner = code.toUpperCase(Locale.ROOT);
        if (failStatus > 0) {
            log.warn("stub: partner {} outage simulation, answering {}", partner, failStatus);
            return ResponseEntity.status(failStatus).build();
        }
        Optional<String> expected = secrets.get("catalog-sync/partners/" + partner);
        if (expected.isPresent() && !expected.get().equals(apiKey)) {
            log.warn("stub: partner {} called with a wrong API key", partner);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        ClassPathResource data = new ClassPathResource("stub/partner-api/" + partner.toLowerCase(Locale.ROOT) + ".json");
        if (!data.exists()) {
            return ResponseEntity.notFound().build();
        }
        JsonNode pages;
        try (InputStream in = data.getInputStream()) {
            pages = json.readTree(in).path("pages");
        }
        JsonNode items = page >= 0 && page < pages.size() ? pages.get(page) : json.createArrayNode();
        log.debug("stub: partner {} page {} -> {} items", partner, page, items.size());
        return ResponseEntity.ok(Map.of("items", items));
    }
}
