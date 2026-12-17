package com.company.catalogsync.config;

import com.company.catalogsync.lock.PartnerLock;
import com.company.catalogsync.lock.impl.ShedLockPartnerLock;
import com.company.catalogsync.notification.EmailNotifier;
import com.company.catalogsync.notification.NotificationPublisher;
import com.company.catalogsync.notification.SqsAlertConsumer;
import com.company.catalogsync.notification.impl.LoggingMailSender;
import com.company.catalogsync.notification.impl.InProcessNotificationPublisher;
import com.company.catalogsync.notification.impl.SnsNotificationPublisher;
import com.company.catalogsync.secrets.SecretsProvider;
import com.company.catalogsync.secrets.impl.AwsSecretsManagerProvider;
import com.company.catalogsync.secrets.impl.ConfigSecretsProvider;
import com.company.catalogsync.storage.ObjectStorage;
import com.company.catalogsync.storage.impl.FilesystemObjectStorage;
import com.company.catalogsync.storage.impl.S3ObjectStorage;

import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.core.LockProvider;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.support.KeepAliveLockProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.integration.jdbc.metadata.JdbcMetadataStore;
import org.springframework.integration.metadata.ConcurrentMetadataStore;
import org.springframework.jdbc.core.JdbcTemplate;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import javax.sql.DataSource;

/**
 * Chooses the adapter behind each port from configuration only (profiles local-fs, aws-dev, aws):
 * no code change between local and AWS.
 */
@Configuration
@Slf4j
public class InfrastructureConfig {

    @Bean
    public ObjectStorage objectStorage(CatalogSyncProperties props, ObjectProvider<S3Client> s3) {
        CatalogSyncProperties.Storage st = props.storage();
        if (st.type() == CatalogSyncProperties.StorageType.S3) {
            return new S3ObjectStorage(s3.getObject(), st.rawBucket(), st.inboundBucket(), props.aws().endpoint() == null);
        }
        return new FilesystemObjectStorage(st.root());
    }

    @Bean
    public NotificationPublisher notificationPublisher(CatalogSyncProperties props, ObjectProvider<SnsClient> sns,
                                                       EmailNotifier emailNotifier) {
        if (props.notifications().publisher() == CatalogSyncProperties.PublisherType.SNS) {
            return new SnsNotificationPublisher(sns.getObject(), props.notifications().topicArn());
        }
        return new InProcessNotificationPublisher(emailNotifier);
    }

    @Bean
    @ConditionalOnProperty(name = "catalog-sync.notifications.publisher", havingValue = "SNS")
    public SqsAlertConsumer sqsAlertConsumer(SqsClient sqs, CatalogSyncProperties props, EmailNotifier notifier, JsonMapper json) {
        return new SqsAlertConsumer(sqs, props.notifications().queueUrl(), notifier, json);
    }

    /**
     * catalog-sync.secrets.provider picks the implementation: AWS (Secrets Manager) or LOCAL
     * (configuration and environment variables). There is no silent fallback from AWS to local values.
     */
    @Bean
    public SecretsProvider secrets(CatalogSyncProperties props, ObjectProvider<SecretsManagerClient> secretsManager) {
        SecretsProvider provider = switch (props.secrets().provider()) {
            case AWS -> new AwsSecretsManagerProvider(secretsManager.getObject());
            case LOCAL -> new ConfigSecretsProvider(props.partnerSecrets());
        };
        log.info("Secrets provider: {}", provider.describe());
        return provider;
    }

    /** No SMTP server (laptop): emails are written to the log and to catalog-sync.notifications.mail-dir. */
    @Bean
    @ConditionalOnProperty(name = "catalog-sync.notifications.email-delivery", havingValue = "LOG")
    public JavaMailSender loggingMailSender(CatalogSyncProperties props) {
        return new LoggingMailSender(props.notifications().mailDir());
    }

    /**
     * SMTP delivery, login user set, SMTP_PASSWORD missing, and smtp-password-missing=LOG (local-fs): the app still
     * starts, but writes emails to the mail-dir instead of sending them, and says so loudly.
     */
    @Bean
    @Conditional(SmtpPasswordCheck.FallBackToLog.class)
    public JavaMailSender smtpPasswordMissingFallback(CatalogSyncProperties props, Environment env) {
        log.warn("""

                ************************************************************************************************
                 EMAIL IS NOT BEING SENT: SMTP_PASSWORD is not set for SMTP user {}.
                 Emails are written to {} instead. Set SMTP_PASSWORD (for Gmail: a 16-letter App Password)
                 and restart to send for real, or set EMAIL_DELIVERY=LOG to silence this warning.
                ************************************************************************************************""",
                env.getProperty("spring.mail.username"), props.notifications().mailDir().toAbsolutePath());
        return new LoggingMailSender(props.notifications().mailDir());
    }

    /** SMTP delivery, login user set, SMTP_PASSWORD missing, no fallback allowed: refuse to start. */
    @Bean
    @Conditional(SmtpPasswordCheck.Fail.class)
    public JavaMailSender smtpPasswordMissing(Environment env) {
        throw new IllegalStateException("SMTP_PASSWORD is not set for SMTP user " + env.getProperty("spring.mail.username")
                + ". Set SMTP_PASSWORD, or EMAIL_DELIVERY=LOG to write emails to files instead.");
    }

    /** ShedLock provider for @SchedulerLock jobs; uses database time so instance clocks do not matter. */
    @Bean
    @Primary
    public LockProvider lockProvider(JdbcTemplate jdbc, CatalogSyncProperties props) {
        return jdbcLockProvider(jdbc, props);
    }

    @Bean(destroyMethod = "shutdown")
    public ScheduledExecutorService lockKeepAliveExecutor() {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "lock-keepalive");
            t.setDaemon(true);
            return t;
        });
    }

    @Bean
    public PartnerLock runLock(JdbcTemplate jdbc, CatalogSyncProperties props, ScheduledExecutorService lockKeepAliveExecutor) {
        KeepAliveLockProvider keepAlive = new KeepAliveLockProvider(jdbcLockProvider(jdbc, props), lockKeepAliveExecutor);
        return new ShedLockPartnerLock(keepAlive, jdbc, props.lock().atMostFor());
    }

    private static JdbcTemplateLockProvider jdbcLockProvider(JdbcTemplate jdbc, CatalogSyncProperties props) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(jdbc)
                .withTableName("shedlock")
                .withLockedByValue(props.instanceId())
                .usingDbTime()
                .build());
    }

    /** Spring Integration metadata store (accept-once file claims) on MySQL. */
    @Bean
    public ConcurrentMetadataStore metadataStore(DataSource dataSource) {
        return new JdbcMetadataStore(dataSource);
    }
}
