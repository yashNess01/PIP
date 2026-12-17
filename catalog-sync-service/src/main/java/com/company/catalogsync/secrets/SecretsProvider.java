package com.company.catalogsync.secrets;

import java.util.Optional;

/**
 * Resolves a secret by name. The name is the same everywhere (for example {@code catalog-sync/partners/FRESHMART},
 * stored on the partner as api_secret_ref); only the implementation changes by configuration
 * ({@code catalog-sync.secrets.provider}):
 * <ul>
 *   <li>AWS: AWS Secrets Manager (profiles aws and aws-dev).</li>
 *   <li>LOCAL: configuration or environment variables, for a laptop without cloud access (profile local-fs).</li>
 * </ul>
 * Callers never log or return the value.
 */
public interface SecretsProvider {

    Optional<String> get(String secretName);

    /** Human-readable name of the backing store, for the startup log and /actuator/info. Never includes values. */
    default String describe() {
        return getClass().getSimpleName();
    }
}
