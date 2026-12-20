package com.yin.ai.platform.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Connection and storage settings for the EmbeddingStore exposed by the starter.
 *
 * <p>{@code pgvector} reuses the application's primary JDBC DataSource (normally configured
 * with {@code spring.datasource.*}); it does not create a second connection pool.
 * {@code elasticsearch} uses the endpoints below. Set {@code type=none} to disable the
 * starter's store entirely and provide your own EmbeddingStore bean.</p>
 */
@ConfigurationProperties(prefix = "ai.platform.vector-store")
public class AiPlatformVectorStoreProperties {

    private boolean enabled = true;

    /** pgvector | elasticsearch | none */
    private String type = "pgvector";

    private Pgvector pgvector = new Pgvector();
    private Elasticsearch elasticsearch = new Elasticsearch();

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public Pgvector getPgvector() { return pgvector; }
    public void setPgvector(Pgvector pgvector) {
        this.pgvector = pgvector == null ? new Pgvector() : pgvector;
    }
    public Elasticsearch getElasticsearch() { return elasticsearch; }
    public void setElasticsearch(Elasticsearch elasticsearch) {
        this.elasticsearch = elasticsearch == null ? new Elasticsearch() : elasticsearch;
    }

    public static class Pgvector {
        /** Table name, optionally schema-qualified. Must be a simple SQL identifier or schema.table. */
        private String table = "ai_vector_store";
        /** Lazily create the vector extension and table on first use. Disable for restricted DB roles. */
        private boolean initializeSchema = true;
        /** Run CREATE EXTENSION IF NOT EXISTS vector. Disable if the DBA preinstalls pgvector. */
        private boolean createExtension = true;

        public String getTable() { return table; }
        public void setTable(String table) { this.table = table; }
        public boolean isInitializeSchema() { return initializeSchema; }
        public void setInitializeSchema(boolean initializeSchema) {
            this.initializeSchema = initializeSchema;
        }
        public boolean isCreateExtension() { return createExtension; }
        public void setCreateExtension(boolean createExtension) {
            this.createExtension = createExtension;
        }
    }

    public static class Elasticsearch {
        /** Comma-separated Elasticsearch hosts, e.g. localhost:9200. */
        private String hosts = "localhost:9200";
        private String username = "elastic";
        /** Secret. No default; inject from environment or Secret. */
        private String password = "";
        private String index = "open-platform-vectors";
        /** Skip TLS certificate verification. Development only. */
        private boolean insecure = false;

        public String getHosts() { return hosts; }
        public void setHosts(String hosts) { this.hosts = hosts; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getIndex() { return index; }
        public void setIndex(String index) { this.index = index; }
        public boolean isInsecure() { return insecure; }
        public void setInsecure(boolean insecure) { this.insecure = insecure; }
    }
}
