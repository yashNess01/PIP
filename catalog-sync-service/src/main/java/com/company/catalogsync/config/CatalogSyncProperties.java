package com.company.catalogsync.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/**
 * All service settings under {@code catalog-sync.*}. Defaults match the design (section 20.3).
 *
 * <p>The class is {@link Validated}: Spring Boot checks every constraint below while it binds the
 * properties, before any bean uses them. A bad value (a negative limit, an invalid cron, an SNS
 * publisher without a topic ARN...) stops the application at startup with the property name and the
 * reason, instead of failing at 02:00 during the nightly run.
 */
@Validated
@ConfigurationProperties("catalog-sync")
public record CatalogSyncProperties(
        @Valid @DefaultValue Market market,
        @Valid @DefaultValue Schedule schedule,
        @Valid @DefaultValue Folder folder,
        @Valid @DefaultValue Limits limits,
        @Valid @DefaultValue Uploads uploads,
        @Valid @DefaultValue RateLimits rateLimits,
        @Valid @DefaultValue Defaults defaults,
        @Valid @DefaultValue Lock lock,
        @Valid @DefaultValue Retention retention,
        @Valid @DefaultValue Validation validation,
        @Valid @DefaultValue Notifications notifications,
        @Valid @DefaultValue Storage storage,
        @Valid @DefaultValue Secrets secrets,
        @Valid @DefaultValue Aws aws,
        @Valid @DefaultValue PartnerApi partnerApi,
        Map<String, String> partnerSecrets,
        String instanceId,
        @DefaultValue("http://localhost:8080") @Pattern(regexp = "https?://.+", message = "must start with http:// or https://") String publicBaseUrl,
        @DefaultValue("4") @Min(1) @Max(32) int parallelPartners) {

    /**
     * Every default lives in a {@link DefaultValue} next to its setting, so setting one key (for example only
     * catalog-sync.limits.upload-max) never resets its siblings to zero or null.
     */
    public CatalogSyncProperties {
        partnerSecrets = partnerSecrets == null ? Map.of() : Map.copyOf(partnerSecrets);
        instanceId = instanceId == null || instanceId.isBlank() ? hostname() : instanceId;
    }

    private static String hostname() {
        String env = System.getenv("HOSTNAME");
        if (env == null || env.isBlank()) {
            env = System.getenv("COMPUTERNAME"); // Windows
        }
        if (env != null && !env.isBlank()) {
            return env;
        }
        try {
            return java.net.InetAddress.getLocalHost().getHostName();
        } catch (java.io.IOException e) {
            return "unknown-host";
        }
    }

    /** Cross-section rules that a single field annotation cannot express. */
    @AssertTrue(message = "catalog-sync.secrets.provider=AWS needs catalog-sync.aws.enabled=true")
    public boolean isSecretsProviderConsistent() {
        return secrets.provider() != SecretsProviderType.AWS || aws.enabled();
    }

    @AssertTrue(message = "catalog-sync.notifications.publisher=SNS needs catalog-sync.aws.enabled=true")
    public boolean isPublisherConsistent() {
        return notifications.publisher() != PublisherType.SNS || aws.enabled();
    }

    @AssertTrue(message = "catalog-sync.storage.type=S3 needs catalog-sync.aws.enabled=true")
    public boolean isStorageConsistent() {
        return storage.type() != StorageType.S3 || aws.enabled();
    }

    public record Market(
            @DefaultValue("IN") @Pattern(regexp = "[A-Z]{2}", message = "must be an ISO 3166 two-letter country code") String country,
            @DefaultValue("INR") @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 three-letter currency code") String currency,
            @DefaultValue("Asia/Kolkata") @NotBlank String timezone) {

        @AssertTrue(message = "timezone must be a valid zone id such as Asia/Kolkata")
        public boolean isTimezoneValid() {
            try {
                ZoneId.of(timezone);
                return true;
            } catch (DateTimeException | NullPointerException e) {
                return false;
            }
        }
    }

    /** nightlyCron "-" switches the built-in nightly job off; the loads are then started from outside (client-job/). */
    public record Schedule(@DefaultValue("0 0 2 * * *") @NotBlank String nightlyCron) {

        @AssertTrue(message = "nightly-cron must be a valid 6-field Spring cron expression, e.g. \"0 0 2 * * *\", or \"-\" to switch the job off")
        public boolean isNightlyCronValid() {
            return Scheduled.CRON_DISABLED.equals(nightlyCron)
                    || (nightlyCron != null && CronExpression.isValidExpression(nightlyCron));
        }
    }

    public enum FolderMode { SCHEDULED, POLLING }

    public record Folder(@DefaultValue("SCHEDULED") @NotNull FolderMode mode, @DefaultValue("30s") @NotNull Duration pollInterval,
                         @DefaultValue("data/inbound") @NotNull Path root, @DefaultValue("10s") @NotNull Duration stableFor) {

        @AssertTrue(message = "poll-interval must be at least 1 second")
        public boolean isPollIntervalValid() {
            return pollInterval == null || pollInterval.toMillis() >= 1000;
        }

        @AssertTrue(message = "stable-for must not be negative")
        public boolean isStableForValid() {
            return stableFor == null || !stableFor.isNegative();
        }
    }

    public record Limits(@DefaultValue("5MB") @NotNull DataSize uploadMax,
                         @DefaultValue("10MB") @NotNull DataSize fileMax,
                         @DefaultValue("10000") @Min(1) @Max(1_000_000) int maxRows,
                         @DefaultValue("1000") @Min(1) @Max(100_000) int chunkSize,
                         @DefaultValue("500") @Min(1) @Max(10_000) int promoteBatch,
                         @DefaultValue("65536") @Min(1024) int maxRowBytes) {

        @AssertTrue(message = "upload-max and file-max must be greater than 0, and upload-max must not exceed file-max")
        public boolean isSizesValid() {
            return uploadMax == null || fileMax == null
                    || (uploadMax.toBytes() > 0 && fileMax.toBytes() > 0 && uploadMax.toBytes() <= fileMax.toBytes());
        }
    }

    /**
     * How POST /ingestions/uploads answers. syncResponse=true: wait for the result and return it (202 only when the file
     * takes longer than syncTimeout); false: always 202, read the result later. Scheduled feeds never wait.
     */
    public record Uploads(@DefaultValue("true") boolean syncResponse, @DefaultValue("30s") @NotNull Duration syncTimeout,
                          @DefaultValue("50") @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal confirmMaxPct,
                          @DefaultValue("24h") @NotNull Duration confirmExpiresAfter,
                          @DefaultValue("20") @Min(1) @Max(200) int maxRowsInResponse) {

        @AssertTrue(message = "sync-timeout must be between 1 second and 5 minutes")
        public boolean isSyncTimeoutValid() {
            return syncTimeout == null || (syncTimeout.toMillis() >= 1000 && syncTimeout.compareTo(Duration.ofMinutes(5)) <= 0);
        }

        @AssertTrue(message = "confirm-expires-after must be positive")
        public boolean isConfirmExpiryValid() {
            return confirmExpiresAfter == null || confirmExpiresAfter.isPositive();
        }
    }

    public record RateLimits(@DefaultValue("60") @Min(1) int perClientPerMinute,
                             @DefaultValue("20") @Min(1) int dryRunsPerPartnerPerHour) {
    }

    public record Defaults(
            @DefaultValue("25") @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal rejectThresholdPct,
            @DefaultValue("20") @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal deactivationGuardPct) {
    }

    public record Lock(@DefaultValue("2h") @NotNull Duration atMostFor, @DefaultValue("1m") @NotNull Duration atLeastFor) {

        @AssertTrue(message = "at-least-for must be shorter than at-most-for, and both positive")
        public boolean isDurationsValid() {
            return atMostFor == null || atLeastFor == null
                    || (!atLeastFor.isNegative() && atMostFor.compareTo(atLeastFor) > 0);
        }
    }

    public record Retention(@DefaultValue("90d") @NotNull Duration rejects, @DefaultValue("7d") @NotNull Duration staging,
                            @DefaultValue("180d") @NotNull Duration inactive, @DefaultValue("365d") @NotNull Duration runs,
                            @DefaultValue("400d") @NotNull Duration raw, @DefaultValue("10m") @NotNull Duration staleRunAfter,
                            @DefaultValue("7d") @NotNull Duration rotatedKeyGrace) {

        @AssertTrue(message = "every retention period must be positive")
        public boolean isPositive() {
            return List.of(nz(rejects), nz(staging), nz(inactive), nz(runs), nz(raw), nz(staleRunAfter), nz(rotatedKeyGrace)).stream()
                    .allMatch(d -> d.isPositive());
        }

        private static Duration nz(Duration d) {
            return d == null ? Duration.ofSeconds(1) : d;
        }
    }

    public record Validation(
            @DefaultValue({"0", "0.25", "3", "5", "18", "40"}) @NotEmpty List<@NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal> gstRates,
            @DefaultValue("10000000.00") @NotNull @Positive BigDecimal maxPrice,
            @DefaultValue({"ELEC-TV", "ELEC-AUD", "ELEC-MOB", "STAT-PEN", "STAT-PAP", "GROC-STAPLE", "GROC-SNACK", "HOME-KITCHEN"})
            @NotEmpty List<@NotBlank String> categories,
            @DefaultValue({"EA", "KG", "G", "L", "ML", "PACK"}) @NotEmpty List<@NotBlank String> units,
            @DefaultValue("2000-01-01") @NotNull LocalDate earliestDate,
            @DefaultValue("365") @Min(0) @Max(3650) int maxDaysAhead) {
    }

    public enum PublisherType { SNS, IN_PROCESS }

    /** How an email leaves the service: real SMTP (SES, or any SMTP server) or written to the log and data/mail (no SMTP server). */
    public enum EmailDelivery { SMTP, LOG }

    public record Notifications(@DefaultValue("IN_PROCESS") @NotNull PublisherType publisher, String topicArn, String queueUrl,
                                @DefaultValue("yash.maheshwari@ness.com") @NotBlank @Email String opsEmail,
                                @DefaultValue("madymaheshwari2000@gmail.com") @NotBlank @Email String fromEmail,
                                @DefaultValue("SMTP") @NotNull EmailDelivery emailDelivery,
                                @DefaultValue("data/mail") @NotNull Path mailDir) {

        @AssertTrue(message = "publisher=SNS needs topic-arn (arn:aws:sns:...) and queue-url")
        public boolean isSnsConfigured() {
            return publisher != PublisherType.SNS
                    || (topicArn != null && topicArn.startsWith("arn:aws:sns:") && queueUrl != null && !queueUrl.isBlank());
        }
    }

    public enum StorageType { FILESYSTEM, S3 }

    public record Storage(@DefaultValue("FILESYSTEM") @NotNull StorageType type, @DefaultValue("data/storage") @NotNull Path root,
                          @DefaultValue("catalog-sync-raw") @NotBlank String rawBucket,
                          @DefaultValue("catalog-sync-inbound") @NotBlank String inboundBucket) {
    }

    /**
     * Where partner credentials come from. LOCAL: catalog-sync.partner-secrets.* or CATALOG_SYNC_SECRET_* environment
     * variables. AWS: AWS Secrets Manager.
     */
    public enum SecretsProviderType { LOCAL, AWS }

    public record Secrets(@DefaultValue("LOCAL") @NotNull SecretsProviderType provider) {
    }

    /** endpoint set = an S3-compatible emulator with dummy credentials; empty = real AWS, default credential chain. */
    public record Aws(boolean enabled, String endpoint, @DefaultValue("ap-south-1") @NotBlank String region) {
        public Aws {
            endpoint = endpoint == null || endpoint.isBlank() ? null : endpoint;
        }
    }

    public record PartnerApi(@DefaultValue("5s") @NotNull Duration connectTimeout, @DefaultValue("30s") @NotNull Duration readTimeout,
                             @DefaultValue("10000") @Min(1) int maxPages, @DefaultValue("5") @Min(1) @Max(20) int maxAttempts,
                             @DefaultValue("2s") @NotNull Duration initialBackoff, @DefaultValue("32s") @NotNull Duration maxBackoff) {

        @AssertTrue(message = "initial-backoff must be positive and not longer than max-backoff")
        public boolean isBackoffValid() {
            return initialBackoff == null || maxBackoff == null
                    || (initialBackoff.isPositive() && initialBackoff.compareTo(maxBackoff) <= 0);
        }
    }
}
