package com.yin.ai.platform.boot;

import io.minio.MinioClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Registers a configured MinIO client when object storage is enabled.
 *
 * <p>The bucket is intentionally not created at startup: bucket provisioning belongs to
 * infrastructure as code or an explicit admin bootstrap step. Applications can inject the
 * configured {@link MinioClient} and create buckets as needed.</p>
 */
@AutoConfiguration
@ConditionalOnClass(MinioClient.class)
@EnableConfigurationProperties(AiPlatformObjectStorageProperties.class)
public class AiPlatformObjectStorageAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(MinioClient.class)
    @ConditionalOnProperty(prefix = "ai.platform.object-storage", name = "enabled",
            havingValue = "true")
    public MinioClient aiPlatformMinioClient(AiPlatformObjectStorageProperties properties) {
        if (properties.getEndpoint() == null || properties.getEndpoint().isBlank()) {
            throw new IllegalArgumentException(
                    "ai.platform.object-storage.endpoint is required when object storage is enabled");
        }
        if (properties.getAccessKey() == null || properties.getAccessKey().isBlank()
                || properties.getSecretKey() == null || properties.getSecretKey().isBlank()) {
            throw new IllegalArgumentException(
                    "ai.platform.object-storage.access-key and secret-key are required; "
                            + "inject them from environment variables or a Secret");
        }
        if (properties.getBucket() == null || properties.getBucket().isBlank()) {
            throw new IllegalArgumentException(
                    "ai.platform.object-storage.bucket must not be blank");
        }
        MinioClient.Builder builder = MinioClient.builder()
                .endpoint(properties.getEndpoint())
                .credentials(properties.getAccessKey(), properties.getSecretKey());
        if (properties.getRegion() != null && !properties.getRegion().isBlank()) {
            builder.region(properties.getRegion());
        }
        return builder.build();
    }
}
