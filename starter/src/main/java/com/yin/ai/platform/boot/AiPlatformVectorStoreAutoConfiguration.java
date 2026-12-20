package com.yin.ai.platform.boot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yin.ai.platform.adapter.rag.vector.PgVectorEmbeddingStore;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.elasticsearch.ElasticsearchEmbeddingStore;
import org.apache.http.HttpHost;
import org.apache.http.auth.AuthScope;
import org.apache.http.auth.UsernamePasswordCredentials;
import org.apache.http.conn.ssl.NoopHostnameVerifier;
import org.apache.http.impl.client.BasicCredentialsProvider;
import org.apache.http.ssl.SSLContexts;
import org.elasticsearch.client.RestClient;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import javax.net.ssl.SSLContext;
import java.util.ArrayList;
import java.util.List;

/**
 * Registers an {@link EmbeddingStore} for the configured vector store backend.
 *
 * <p>{@code pgvector} reuses the application's primary {@link DataSource} and creates its
 * table lazily on first use. {@code elasticsearch} builds a dedicated RestClient from
 * {@code ai.platform.vector-store.elasticsearch.*} and registers an Elasticsearch-backed
 * store. Both bean methods back off when the application provides its own store.</p>
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"})
@EnableConfigurationProperties(AiPlatformVectorStoreProperties.class)
@ConditionalOnClass(EmbeddingStore.class)
@ConditionalOnProperty(prefix = "ai.platform.vector-store", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class AiPlatformVectorStoreAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "ai.platform.vector-store", name = "type",
            havingValue = "pgvector", matchIfMissing = true)
    @ConditionalOnClass({JdbcTemplate.class, DataSource.class})
    @ConditionalOnBean(DataSource.class)
    static class PgVectorConfiguration {

        @Bean
        @ConditionalOnMissingBean(EmbeddingStore.class)
        public EmbeddingStore<TextSegment> aiPlatformPgVectorEmbeddingStore(
                DataSource dataSource, AiPlatformVectorStoreProperties properties) {
            AiPlatformVectorStoreProperties.Pgvector pg = properties.getPgvector();
            return new PgVectorEmbeddingStore(
                    new JdbcTemplate(dataSource),
                    new ObjectMapper(),
                    pg.getTable(),
                    pg.isInitializeSchema(),
                    pg.isCreateExtension());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "ai.platform.vector-store", name = "type",
            havingValue = "elasticsearch")
    @ConditionalOnClass({ElasticsearchEmbeddingStore.class, RestClient.class})
    static class ElasticsearchConfiguration {

        @Bean(destroyMethod = "close")
        @ConditionalOnMissingBean(RestClient.class)
        public RestClient aiPlatformElasticsearchRestClient(
                AiPlatformVectorStoreProperties properties) {
            return buildRestClient(properties.getElasticsearch());
        }

        @Bean
        @ConditionalOnMissingBean(EmbeddingStore.class)
        public EmbeddingStore<TextSegment> aiPlatformElasticsearchEmbeddingStore(
                RestClient restClient, AiPlatformVectorStoreProperties properties) {
            if (properties.getElasticsearch().getIndex() == null
                    || properties.getElasticsearch().getIndex().isBlank()) {
                throw new IllegalArgumentException(
                        "ai.platform.vector-store.elasticsearch.index must not be blank");
            }
            return ElasticsearchEmbeddingStore.builder()
                    .restClient(restClient)
                    .indexName(properties.getElasticsearch().getIndex())
                    .build();
        }

        private static RestClient buildRestClient(
                AiPlatformVectorStoreProperties.Elasticsearch elasticsearch) {
            if (elasticsearch.getHosts() == null || elasticsearch.getHosts().isBlank()) {
                throw new IllegalArgumentException(
                        "ai.platform.vector-store.elasticsearch.hosts must not be blank");
            }
            List<HttpHost> hosts = new ArrayList<>();
            for (String host : elasticsearch.getHosts().split(",")) {
                if (!host.isBlank()) {
                    hosts.add(HttpHost.create(host.trim()));
                }
            }
            if (hosts.isEmpty()) {
                throw new IllegalArgumentException(
                        "ai.platform.vector-store.elasticsearch.hosts must not be blank");
            }
            RestClientBuilderCustomizer customizer = new RestClientBuilderCustomizer(elasticsearch);
            return customizer.build(hosts.toArray(HttpHost[]::new));
        }
    }

    private static final class RestClientBuilderCustomizer {
        private final AiPlatformVectorStoreProperties.Elasticsearch elasticsearch;

        private RestClientBuilderCustomizer(AiPlatformVectorStoreProperties.Elasticsearch elasticsearch) {
            this.elasticsearch = elasticsearch;
        }

        private RestClient build(HttpHost[] hosts) {
            var builder = RestClient.builder(hosts);
            boolean hasPassword = elasticsearch.getPassword() != null
                    && !elasticsearch.getPassword().isBlank();
            boolean insecure = elasticsearch.isInsecure();
            if (hasPassword || insecure) {
                SSLContext sslContext = null;
                if (insecure && elasticsearch.getHosts().startsWith("https")) {
                    try {
                        sslContext = SSLContexts.custom()
                                .loadTrustMaterial(null, (chain, authType) -> true)
                                .build();
                    } catch (Exception e) {
                        throw new IllegalStateException(
                                "failed to build insecure Elasticsearch TLS context", e);
                    }
                }
                final SSLContext finalSslContext = sslContext;
                builder.setHttpClientConfigCallback(httpClient -> {
                    if (hasPassword) {
                        BasicCredentialsProvider provider = new BasicCredentialsProvider();
                        provider.setCredentials(AuthScope.ANY,
                                new UsernamePasswordCredentials(
                                        elasticsearch.getUsername(), elasticsearch.getPassword()));
                        httpClient.setDefaultCredentialsProvider(provider);
                    }
                    if (finalSslContext != null) {
                        httpClient.setSSLContext(finalSslContext);
                        httpClient.setSSLHostnameVerifier(NoopHostnameVerifier.INSTANCE);
                    }
                    return httpClient;
                });
            }
            return builder.build();
        }
    }
}
