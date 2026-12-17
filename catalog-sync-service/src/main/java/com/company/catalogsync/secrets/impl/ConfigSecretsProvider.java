package com.company.catalogsync.secrets.impl;

import com.company.catalogsync.secrets.SecretsProvider;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Local secrets (profile local-fs): first {@code catalog-sync.partner-secrets.<name>},
 * then the environment variable CATALOG_SYNC_SECRET_&lt;NAME&gt; (upper case, non-alphanumerics become _).
 * For example {@code catalog-sync/partners/FRESHMART} is read from CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART.
 * Real values live only in the environment or a git-ignored .env file, never in the repository.
 */
public class ConfigSecretsProvider implements SecretsProvider {

    private final Map<String, String> configured;
    private final UnaryOperator<String> environment;

    public ConfigSecretsProvider(Map<String, String> configured) {
        this(configured, System::getenv);
    }

    /** Test seam: the environment lookup is injected. */
    public ConfigSecretsProvider(Map<String, String> configured, UnaryOperator<String> environment) {
        this.configured = configured;
        this.environment = environment;
    }

    @Override
    public Optional<String> get(String secretName) {
        if (secretName == null || secretName.isBlank()) {
            return Optional.empty();
        }
        String value = configured.get(secretName);
        if (value == null || value.isBlank()) {
            value = environment.apply(envName(secretName));
        }
        return Optional.ofNullable(value).filter(v -> !v.isBlank());
    }

    @Override
    public String describe() {
        return "LOCAL (catalog-sync.partner-secrets / CATALOG_SYNC_SECRET_* environment variables)";
    }

    public static String envName(String secretName) {
        return "CATALOG_SYNC_SECRET_" + secretName.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
    }
}
