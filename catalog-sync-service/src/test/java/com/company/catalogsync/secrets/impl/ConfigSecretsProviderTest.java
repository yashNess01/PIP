package com.company.catalogsync.secrets.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Local secrets provider: configuration, then environment variables")
class ConfigSecretsProviderTest {

    private static final String NAME = "catalog-sync/partners/FRESHMART";

    @Test
    void readsTheConfiguredValueFirst() {
        var p = new ConfigSecretsProvider(Map.of(NAME, "from-config"), env -> "from-env");
        assertThat(p.get(NAME)).contains("from-config");
    }

    @Test
    void fallsBackToTheEnvironmentVariableNamedAfterTheSecret() {
        Map<String, String> env = Map.of("CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART", "from-env");
        var p = new ConfigSecretsProvider(Map.of(), env::get);
        assertThat(p.get(NAME)).contains("from-env");
    }

    @Test
    void environmentVariableNameIsUpperCaseWithUnderscores() {
        assertThat(ConfigSecretsProvider.envName("catalog-sync/partners/FreshMart.v2"))
                .isEqualTo("CATALOG_SYNC_SECRET_CATALOG_SYNC_PARTNERS_FRESHMART_V2");
    }

    @Test
    void missingOrBlankSecretIsEmpty() {
        var p = new ConfigSecretsProvider(Map.of(NAME, "  "), env -> null);
        assertThat(p.get(NAME)).isEmpty();
        assertThat(p.get("unknown")).isEmpty();
        assertThat(p.get(null)).isEmpty();
    }

    @Test
    void describeNeverContainsValues() {
        var p = new ConfigSecretsProvider(Map.of(NAME, "s3cr3t"), env -> null);
        assertThat(p.describe()).startsWith("LOCAL").doesNotContain("s3cr3t");
    }
}
