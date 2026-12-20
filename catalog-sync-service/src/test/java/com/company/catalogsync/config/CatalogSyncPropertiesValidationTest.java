package com.company.catalogsync.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fail fast: a wrong catalog-sync.* value must stop the application at startup and name the property,
 * instead of surfacing at 02:00 in the nightly run.
 */
@DisplayName("Validated configuration (catalog-sync.*)")
class CatalogSyncPropertiesValidationTest {

    @Configuration
    @EnableConfigurationProperties(CatalogSyncProperties.class)
    static class Props {
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(Props.class);

    @Test
    void defaultsFromTheDesignAreValid() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed();
            CatalogSyncProperties p = ctx.getBean(CatalogSyncProperties.class);
            assertThat(p.limits().maxRows()).isEqualTo(10_000);
            assertThat(p.defaults().rejectThresholdPct()).isEqualByComparingTo("25");
            assertThat(p.secrets().provider()).isEqualTo(CatalogSyncProperties.SecretsProviderType.LOCAL);
            assertThat(p.validation().maxDaysAhead()).isEqualTo(365);
        });
    }

    @Test
    void theShippedApplicationYamlValuesAreValid() {
        runner.withPropertyValues(
                "catalog-sync.schedule.nightly-cron=0 0 2 * * *",
                "catalog-sync.limits.upload-max=5MB", "catalog-sync.limits.file-max=10MB",
                "catalog-sync.folder.mode=POLLING", "catalog-sync.folder.poll-interval=15s",
                "catalog-sync.notifications.email-delivery=LOG",
                "catalog-sync.validation.earliest-date=2000-01-01").run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void nightlyJobCanBeSwitchedOff() {
        runner.withPropertyValues("catalog-sync.schedule.nightly-cron=-").run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @ParameterizedTest(name = "{0}={1} is refused")
    @CsvSource(delimiter = '|', value = {
            "catalog-sync.defaults.reject-threshold-pct   | 120          | rejectThresholdPct",
            "catalog-sync.defaults.deactivation-guard-pct | -1           | deactivationGuardPct",
            "catalog-sync.limits.max-rows                 | 0            | maxRows",
            "catalog-sync.limits.chunk-size               | -5           | chunkSize",
            "catalog-sync.limits.upload-max               | 20MB         | upload-max must not exceed file-max",
            "catalog-sync.schedule.nightly-cron           | 0 0 25 * * * | nightly-cron must be a valid",
            "catalog-sync.market.timezone                 | India/Delhi  | timezone must be a valid zone id",
            "catalog-sync.market.currency                 | rupees       | ISO 4217",
            "catalog-sync.uploads.confirm-max-pct         | 120          | confirmMaxPct",
            "catalog-sync.uploads.sync-timeout            | 0s           | sync-timeout must be between",
            "catalog-sync.rate-limits.per-client-per-minute | 0          | perClientPerMinute",
            "catalog-sync.notifications.ops-email         | not-an-email | opsEmail",
            "catalog-sync.validation.max-price            | 0            | maxPrice",
            "catalog-sync.validation.max-days-ahead       | -1           | maxDaysAhead",
            "catalog-sync.parallel-partners               | 100          | parallelPartners",
            "catalog-sync.public-base-url                 | localhost    | must start with http",
            "catalog-sync.lock.at-least-for               | 3h           | at-least-for must be shorter"
    })
    void badValueStopsStartupAndNamesTheProblem(String property, String value, String expectedInMessage) {
        runner.withPropertyValues(property + "=" + value).run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(fullMessage(ctx.getStartupFailure())).contains(expectedInMessage);
        });
    }

    @Test
    void awsSecretsManagerNeedsTheAwsClients() {
        runner.withPropertyValues("catalog-sync.secrets.provider=AWS").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(fullMessage(ctx.getStartupFailure())).contains("secrets.provider=AWS needs catalog-sync.aws.enabled=true");
        });
        runner.withPropertyValues("catalog-sync.secrets.provider=AWS", "catalog-sync.aws.enabled=true")
                .run(ctx -> assertThat(ctx).hasNotFailed());
    }

    @Test
    void snsPublisherNeedsATopicAndAQueue() {
        runner.withPropertyValues("catalog-sync.aws.enabled=true", "catalog-sync.notifications.publisher=SNS").run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(fullMessage(ctx.getStartupFailure())).contains("publisher=SNS needs topic-arn");
        });
    }

    @Test
    void unknownEnumValueIsRefused() {
        runner.withPropertyValues("catalog-sync.folder.mode=SOMETIMES").run(ctx -> assertThat(ctx).hasFailed());
    }

    private static String fullMessage(Throwable t) {
        StringBuilder sb = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause()) {
            sb.append(c.getMessage()).append('\n');
        }
        return sb.toString();
    }
}
