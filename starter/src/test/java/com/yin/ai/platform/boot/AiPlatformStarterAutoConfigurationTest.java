package com.yin.ai.platform.boot;

import com.yin.ai.platform.adapter.model.OpenAiCompatibleModelClient;
import com.yin.ai.platform.adapter.rag.embedding.OpenAiCompatibleEmbeddingModel;
import com.yin.ai.platform.adapter.rag.vector.PgVectorEmbeddingStore;
import com.yin.ai.platform.core.agent.AgentRuntime;
import com.yin.ai.platform.core.model.ModelClient;
import com.yin.ai.platform.starter.AiPlatformCoreAutoConfiguration;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.elasticsearch.ElasticsearchEmbeddingStore;
import io.minio.MinioClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import javax.sql.DataSource;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AiPlatformStarterAutoConfigurationTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    AiPlatformModelAutoConfiguration.class,
                    AiPlatformEmbeddingAutoConfiguration.class,
                    AiPlatformVectorStoreAutoConfiguration.class,
                    AiPlatformObjectStorageAutoConfiguration.class,
                    AiPlatformRedisAutoConfiguration.class));

    @Test
    void modelConfigCreatesCoreModelClientAndAgentRuntime() {
        context.withConfiguration(AutoConfigurations.of(AiPlatformCoreAutoConfiguration.class))
                .withPropertyValues(
                        "ai.platform.model.enabled=true",
                        "ai.platform.model.api-key=test-key",
                        "ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.enabled=false")
                .run(app -> {
                    assertThat(app).hasSingleBean(ModelClient.class);
                    assertThat(app.getBean(ModelClient.class))
                            .isInstanceOf(OpenAiCompatibleModelClient.class);
                    assertThat(app).hasSingleBean(AgentRuntime.class);
                    AiPlatformModelProperties properties = app.getBean(AiPlatformModelProperties.class);
                    assertThat(properties.getApiKey()).isEqualTo("test-key");
                    assertThat(properties.getProvider()).isEqualTo("deepseek");
                    assertThat(properties.getModel()).isEqualTo("deepseek-flash");
                });
    }

    @Test
    void modelConfigIsOptIn() {
        context.withConfiguration(AutoConfigurations.of(AiPlatformCoreAutoConfiguration.class))
                .withPropertyValues("ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.enabled=false")
                .run(app -> {
                    assertThat(app).doesNotHaveBean(ModelClient.class);
                    assertThat(app).doesNotHaveBean(AgentRuntime.class);
                    assertThat(app).hasSingleBean(AiPlatformModelProperties.class);
                    assertThat(app.getBean(AiPlatformModelProperties.class).getApiKey()).isEmpty();
                });
    }

    @Test
    void apiKeyCanComeFromAnEnvironmentPropertySource() {
        context.withConfiguration(AutoConfigurations.of(AiPlatformCoreAutoConfiguration.class))
                .withInitializer(app -> app.getEnvironment().getPropertySources().addFirst(
                        new SystemEnvironmentPropertySource("test-env",
                                Map.of("AI_PLATFORM_MODEL_API_KEY", "from-env"))))
                .withPropertyValues(
                        "ai.platform.model.enabled=true",
                        "ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.enabled=false")
                .run(app -> assertThat(app.getBean(AiPlatformModelProperties.class).getApiKey())
                        .isEqualTo("from-env"));
    }

    @Test
    void defaultEmbeddingIsLocalBge() {
        context.withPropertyValues("ai.platform.model.enabled=false").run(app -> {
            assertThat(app).hasSingleBean(EmbeddingModel.class);
            assertThat(app.getBean(EmbeddingModel.class).getClass().getName())
                    .contains("BgeSmallZhEmbeddingModel");
            assertThat(app.getBean(AiPlatformEmbeddingProperties.class).getProvider())
                    .isEqualTo("local-bge");
        });
    }

    @Test
    void openAiCompatibleEmbeddingReadsConnectionProperties() {
        context.withPropertyValues(
                        "ai.platform.model.enabled=false",
                        "ai.platform.embedding.provider=openai-compatible",
                        "ai.platform.embedding.api-url=http://localhost:9000/v1/embeddings",
                        "ai.platform.embedding.model=test-embedding")
                .run(app -> {
                    assertThat(app).hasSingleBean(EmbeddingModel.class);
                    assertThat(app.getBean(EmbeddingModel.class))
                            .isInstanceOf(OpenAiCompatibleEmbeddingModel.class);
                    assertThat(app.getBean(EmbeddingModel.class).dimension()).isEqualTo(512);
                });
    }

    @Test
    void customEmbeddingBeanBacksOff() {
        context.withUserConfiguration(CustomEmbeddingConfiguration.class)
                .withPropertyValues("ai.platform.model.enabled=false",
                        "ai.platform.embedding.enabled=false")
                .run(app -> assertThat(app.getBean(EmbeddingModel.class))
                        .isSameAs(CustomEmbeddingConfiguration.EMBEDDING));
    }

    @Test
    void pgvectorStoreUsesPrimaryDataSource() {
        context.withUserConfiguration(DataSourceConfiguration.class)
                .withPropertyValues(
                        "ai.platform.model.enabled=false",
                        "ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.type=pgvector",
                        "ai.platform.vector-store.pgvector.table=open_platform_vectors")
                .run(app -> {
                    assertThat(app).hasSingleBean(EmbeddingStore.class);
                    assertThat(app.getBean(EmbeddingStore.class))
                            .isInstanceOf(PgVectorEmbeddingStore.class);
                    assertThat(app.getBean(AiPlatformVectorStoreProperties.class)
                            .getPgvector().getTable()).isEqualTo("open_platform_vectors");
                });
    }

    @Test
    void elasticsearchVectorStoreReadsConnectionProperties() {
        context.withPropertyValues(
                        "ai.platform.model.enabled=false",
                        "ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.type=elasticsearch",
                        "ai.platform.vector-store.elasticsearch.hosts=localhost:9200",
                        "ai.platform.vector-store.elasticsearch.index=test-vectors")
                .run(app -> {
                    assertThat(app).hasSingleBean(EmbeddingStore.class);
                    assertThat(app.getBean(EmbeddingStore.class))
                            .isInstanceOf(ElasticsearchEmbeddingStore.class);
                    assertThat(app.getBean(AiPlatformVectorStoreProperties.class)
                            .getElasticsearch().getIndex()).isEqualTo("test-vectors");
                });
    }

    @Test
    void objectStorageIsOptInAndCreatesMinioClient() {
        context.withPropertyValues("ai.platform.model.enabled=false",
                        "ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.enabled=false")
                .run(app -> assertThat(app).doesNotHaveBean(MinioClient.class));

        context.withPropertyValues(
                        "ai.platform.model.enabled=false",
                        "ai.platform.embedding.enabled=false",
                        "ai.platform.vector-store.enabled=false",
                        "ai.platform.object-storage.enabled=true",
                        "ai.platform.object-storage.endpoint=http://localhost:9000",
                        "ai.platform.object-storage.access-key=test-access",
                        "ai.platform.object-storage.secret-key=test-secret",
                        "ai.platform.object-storage.bucket=test-bucket")
                .run(app -> {
                    assertThat(app).hasSingleBean(MinioClient.class);
                    assertThat(app.getBean(AiPlatformObjectStorageProperties.class).getBucket())
                            .isEqualTo("test-bucket");
                });
    }

    @Test
    void redisIsDisabledByDefault() {
        context.withPropertyValues("ai.platform.model.enabled=false",
                        "ai.platform.embedding.enabled=false")
                .run(app -> assertThat(app).doesNotHaveBean(org.redisson.api.RedissonClient.class));
    }

    @Test
    void redisPropertiesMapToRedissonConnectionConfig() {
        AiPlatformRedisProperties properties = new AiPlatformRedisProperties();
        properties.setUrl("rediss://redis.example.test:6380");
        properties.setUsername("platform");
        properties.setPassword("redis-secret");
        properties.setDatabase(3);
        properties.setTimeout(java.time.Duration.ofSeconds(2));
        properties.setConnectTimeout(java.time.Duration.ofSeconds(7));
        properties.setClientName("unit-test");

        var singleServer = AiPlatformRedisAutoConfiguration.redissonConfig(properties)
                .useSingleServer();

        assertThat(singleServer.getAddress()).isEqualTo("rediss://redis.example.test:6380");
        assertThat(singleServer.getUsername()).isEqualTo("platform");
        assertThat(singleServer.getPassword()).isEqualTo("redis-secret");
        assertThat(singleServer.getDatabase()).isEqualTo(3);
        assertThat(singleServer.getTimeout()).isEqualTo(2000);
        assertThat(singleServer.getConnectTimeout()).isEqualTo(7000);
        assertThat(singleServer.getClientName()).isEqualTo("unit-test");
    }

    @Configuration(proxyBeanMethods = false)
    static class DataSourceConfiguration {
        @Bean
        DataSource dataSource() {
            return mock(DataSource.class);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomEmbeddingConfiguration {
        static final EmbeddingModel EMBEDDING = mock(EmbeddingModel.class);

        @Bean
        EmbeddingModel customEmbeddingModel() {
            return EMBEDDING;
        }
    }
}
