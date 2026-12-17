package com.company.catalogsync.client;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.ApiAuthType;
import com.company.catalogsync.enums.ApiPagination;
import com.company.catalogsync.exception.SourceRejectedException;
import com.company.catalogsync.exception.SourceUnavailableException;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.secrets.SecretsProvider;
import com.company.catalogsync.util.TempFiles;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedWriter;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;

/**
 * Pulls a partner's catalog page by page into one NDJSON file.
 *
 * <p>Contract (configurable per partner): {@code GET {base}/products?page=N&size=S} (PAGE) or
 * {@code GET {base}/products?size=S&cursor=C} (CURSOR), returning {@code {"items":[...], "nextCursor":"..."}}.
 * Paging stops at an empty page or a missing cursor; a max-pages guard stops a broken cursor.
 * Timeouts, connection errors, 429, 502, 503 and 504 are retried with exponential backoff and jitter
 * (Retry-After honoured up to 60 s); other errors fail the run at once.
 */
@Component
@Slf4j
public class PartnerApiClient implements PartnerApiSource {

    private static final Set<Integer> TRANSIENT = Set.of(429, 502, 503, 504);

    private final RestClient http;
    private final JsonMapper json;
    private final SecretsProvider secrets;
    private final CatalogSyncProperties.PartnerApi cfg;
    private final RetryTemplate retry;

    public PartnerApiClient(RestClient.Builder builder, JsonMapper json, SecretsProvider secrets, CatalogSyncProperties props) {
        this.cfg = props.partnerApi();
        HttpClient client = HttpClient.newBuilder().connectTimeout(cfg.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(cfg.readTimeout());
        this.http = builder.requestFactory(factory).build();
        this.json = json;
        this.secrets = secrets;
        Duration delay = cfg.initialBackoff();
        this.retry = new RetryTemplate(RetryPolicy.builder()
                .maxRetries(cfg.maxAttempts() - 1)
                .delay(delay)
                .multiplier(2)
                .maxDelay(cfg.maxBackoff())
                .jitter(Duration.ofMillis(Math.max(1, delay.toMillis() / 5)))
                .includes(TransientApiException.class)
                .build());
    }

    @Override
    public Path downloadAll(PartnerConfig partner) throws Exception {
        if (partner.apiBaseUrl() == null) {
            throw new SourceRejectedException("Partner " + partner.code() + " has no API base URL", null);
        }
        String credential = partner.apiAuthType() == ApiAuthType.NONE ? null
                : secrets.get(partner.apiSecretRef()).orElseThrow(() -> new SourceRejectedException(
                        "Secret " + partner.apiSecretRef() + " for partner " + partner.code() + " not found", null));
        Path out = TempFiles.newFile(".ndjson");
        int pageSize = partner.apiPageSize() > 0 ? partner.apiPageSize() : 500;
        boolean cursorMode = partner.apiPagination() == ApiPagination.CURSOR;
        int items = 0;
        try (BufferedWriter w = Files.newBufferedWriter(out, StandardCharsets.UTF_8)) {
            String cursor = null;
            for (int page = 0; page < cfg.maxPages(); page++) {
                UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(partner.apiBaseUrl()).path("/products")
                        .queryParam("size", pageSize);
                if (cursorMode) {
                    if (cursor != null) {
                        uri.queryParam("cursor", cursor);
                    }
                } else {
                    uri.queryParam("page", page);
                }
                String url = uri.build().toUriString();
                JsonNode body = fetch(url, partner.apiAuthType(), credential);
                JsonNode list = body.path("items");
                if (!list.isArray() || list.isEmpty()) {
                    break;
                }
                for (JsonNode item : list) {
                    w.write(json.writeValueAsString(item));
                    w.newLine();
                    items++;
                }
                if (cursorMode) {
                    JsonNode next = body.path("nextCursor");
                    cursor = next.isMissingNode() || next.isNull() || next.asString().isBlank() ? null : next.asString();
                    if (cursor == null) {
                        break;
                    }
                }
                if (page == cfg.maxPages() - 1) {
                    throw new SourceRejectedException("Max pages (" + cfg.maxPages() + ") reached; the cursor may be broken", null);
                }
            }
        } catch (RuntimeException | java.io.IOException e) {
            Files.deleteIfExists(out);
            throw e;
        }
        log.info("Partner {}: downloaded {} items from the API", partner.code(), items);
        return out;
    }

    private JsonNode fetch(String url, ApiAuthType auth, String credential) {
        try {
            return retry.execute(() -> {
                try {
                    String body = http.get().uri(url)
                            .headers(h -> {
                                if (auth == ApiAuthType.API_KEY) {
                                    h.set("X-API-Key", credential);
                                } else if (auth == ApiAuthType.BEARER) {
                                    h.setBearerAuth(credential);
                                }
                            })
                            .retrieve().body(String.class);
                    return json.readTree(body == null ? "{}" : body);
                } catch (RestClientResponseException e) {
                    int status = e.getStatusCode().value();
                    if (TRANSIENT.contains(status)) {
                        honourRetryAfter(e);
                        throw new TransientApiException("HTTP " + status + " from " + url, e);
                    }
                    throw new SourceRejectedException("HTTP " + status + " from partner API " + url, e);
                } catch (ResourceAccessException e) {
                    throw new TransientApiException("I/O error calling " + url + ": " + e.getMessage(), e);
                }
            });
        } catch (RetryException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SourceRejectedException sre) {
                throw sre;
            }
            throw new SourceUnavailableException("Partner API still failing after " + cfg.maxAttempts() + " attempts: "
                    + (cause == null ? e.getMessage() : cause.getMessage()), cause);
        }
    }

    private static void honourRetryAfter(RestClientResponseException e) {
        if (e.getStatusCode().value() != 429 || e.getResponseHeaders() == null) {
            return;
        }
        String retryAfter = e.getResponseHeaders().getFirst("Retry-After");
        if (retryAfter == null) {
            return;
        }
        try {
            long seconds = Math.min(60, Long.parseLong(retryAfter.trim()));
            Thread.sleep(seconds * 1000);
        } catch (NumberFormatException ignored) {
            // HTTP-date form: rely on the backoff
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    /** Retryable partner API failure. */
    static class TransientApiException extends RuntimeException {
        TransientApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
