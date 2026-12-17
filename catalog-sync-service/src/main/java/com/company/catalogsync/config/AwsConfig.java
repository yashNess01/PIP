package com.company.catalogsync.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.net.URI;

/**
 * AWS SDK v2 clients. On AWS they use the default credential chain (ECS task role). Locally
 * {@code catalog-sync.aws.endpoint} points them at another endpoint (an S3-compatible emulator) with dummy credentials.
 */
@Configuration
@ConditionalOnProperty(name = "catalog-sync.aws.enabled", havingValue = "true")
public class AwsConfig {

    private final CatalogSyncProperties.Aws aws;

    public AwsConfig(CatalogSyncProperties props) {
        this.aws = props.aws();
    }

    private AwsCredentialsProvider credentials() {
        return aws.endpoint() == null ? DefaultCredentialsProvider.builder().build()
                : StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));
    }

    private <B extends software.amazon.awssdk.awscore.client.builder.AwsClientBuilder<B, ?>> B configure(B builder) {
        builder.region(Region.of(aws.region())).credentialsProvider(credentials());
        if (aws.endpoint() != null) {
            builder.endpointOverride(URI.create(aws.endpoint()));
        }
        return builder;
    }

    @Bean(destroyMethod = "close")
    public S3Client s3Client() {
        return configure(S3Client.builder()).httpClient(UrlConnectionHttpClient.create())
                .forcePathStyle(aws.endpoint() != null).build();
    }

    @Bean(destroyMethod = "close")
    public SnsClient snsClient() {
        return configure(SnsClient.builder()).httpClient(UrlConnectionHttpClient.create()).build();
    }

    @Bean(destroyMethod = "close")
    public SqsClient sqsClient() {
        return configure(SqsClient.builder()).httpClient(UrlConnectionHttpClient.create()).build();
    }

    @Bean(destroyMethod = "close")
    public SecretsManagerClient secretsManagerClient() {
        return configure(SecretsManagerClient.builder()).httpClient(UrlConnectionHttpClient.create()).build();
    }
}
