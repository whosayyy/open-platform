package com.yin.ai.platform.adapter.rag.vector;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.store.embedding.EmbeddingMatch;
import dev.langchain4j.store.embedding.EmbeddingSearchRequest;
import dev.langchain4j.store.embedding.EmbeddingSearchResult;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.filter.Filter;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * PostgreSQL + pgvector backed {@link EmbeddingStore}.
 *
 * <p>The table stores a vector column without a fixed dimension so that changing embedding
 * models is possible after clearing the table. A dimension mismatch is reported by PostgreSQL
 * on insert/search. No ANN index is created automatically; add an HNSW/IVFFlat index after the
 * corpus and embedding dimension are stable. The configured table name must be a simple
 * identifier or {@code schema.table} (letters, digits, underscores).</p>
 *
 * <p>The schema is created lazily on first use, so constructing the bean does not require a
 * live database connection but the configured JDBC data source must be able to run
 * {@code CREATE EXTENSION vector} unless schema initialization is disabled.</p>
 */
public final class PgVectorEmbeddingStore implements EmbeddingStore<TextSegment> {

    private static final Pattern IDENTIFIER =
            Pattern.compile("^[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)?$");

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String table;
    private final boolean initializeSchema;
    private final boolean createExtension;
    private final Object schemaMonitor = new Object();
    private volatile boolean schemaReady;

    public PgVectorEmbeddingStore(JdbcTemplate jdbc, ObjectMapper json, String table,
                                  boolean initializeSchema, boolean createExtension) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.json = Objects.requireNonNull(json, "json");
        if (table == null || !IDENTIFIER.matcher(table).matches()) {
            throw new IllegalArgumentException(
                    "pgvector table must be schema.table or table using [A-Za-z0-9_]");
        }
        this.table = table;
        this.initializeSchema = initializeSchema;
        this.createExtension = createExtension;
    }

    @Override
    public String add(Embedding embedding) {
        ensureSchema();
        return insert(embedding, null);
    }

    @Override
    public void add(String id, Embedding embedding) {
        ensureSchema();
        insertWithId(id, embedding, null);
    }

    @Override
    public String add(Embedding embedding, TextSegment embedded) {
        ensureSchema();
        return insert(embedding, embedded);
    }

    @Override
    public List<String> addAll(List<Embedding> embeddings) {
        return addAll(embeddings, null);
    }

    @Override
    public List<String> addAll(List<Embedding> embeddings, List<TextSegment> embedded) {
        if (embeddings == null || embeddings.isEmpty()) {
            return List.of();
        }
        if (embedded != null && embedded.size() != embeddings.size()) {
            throw new IllegalArgumentException("embeddings and segments must have the same size");
        }
        ensureSchema();
        List<String> ids = new ArrayList<>(embeddings.size());
        List<Object[]> args = new ArrayList<>(embeddings.size());
        for (int i = 0; i < embeddings.size(); i++) {
            String id = UUID.randomUUID().toString();
            ids.add(id);
            TextSegment segment = embedded == null ? null : embedded.get(i);
            args.add(new Object[]{id, vectorLiteral(embeddings.get(i)),
                    segment == null ? "" : segment.text(), metadataJson(segment)});
        }
        jdbc.batchUpdate("INSERT INTO " + table
                + " (id, embedding, text, metadata) VALUES (?, CAST(? AS vector), ?, CAST(? AS jsonb))",
                args);
        return ids;
    }

    @Override
    public void addAll(List<String> ids, List<Embedding> embeddings, List<TextSegment> embedded) {
        if (ids == null || embeddings == null || ids.size() != embeddings.size()
                || (embedded != null && embedded.size() != ids.size())) {
            throw new IllegalArgumentException("ids, embeddings and segments must have the same size");
        }
        if (ids.isEmpty()) {
            return;
        }
        ensureSchema();
        List<Object[]> args = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            TextSegment segment = embedded == null ? null : embedded.get(i);
            args.add(new Object[]{ids.get(i), vectorLiteral(embeddings.get(i)),
                    segment == null ? "" : segment.text(), metadataJson(segment)});
        }
        jdbc.batchUpdate("INSERT INTO " + table
                + " (id, embedding, text, metadata) VALUES (?, CAST(? AS vector), ?, CAST(? AS jsonb))",
                args);
    }

    @Override
    public void remove(String id) {
        if (id == null || id.isBlank()) {
            return;
        }
        ensureSchema();
        // DocumentIngestor removes by document id, while the embedding store's own contract
        // uses the generated embedding id. Support both so platform removal works.
        jdbc.update("DELETE FROM " + table + " WHERE id = ? OR metadata->>'docId' = ?", id, id);
    }

    @Override
    public void removeAll(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        ensureSchema();
        for (String id : ids) {
            if (id != null && !id.isBlank()) {
                jdbc.update("DELETE FROM " + table + " WHERE id = ? OR metadata->>'docId' = ?",
                        id, id);
            }
        }
    }

    @Override
    public void removeAll() {
        ensureSchema();
        jdbc.update("DELETE FROM " + table);
    }

    @Override
    public void removeAll(Filter filter) {
        throw new UnsupportedOperationException(
                "metadata filter deletion is not supported by PgVectorEmbeddingStore");
    }

    @Override
    public EmbeddingSearchResult<TextSegment> search(EmbeddingSearchRequest request) {
        Objects.requireNonNull(request, "request");
        if (request.filter() != null) {
            throw new UnsupportedOperationException(
                    "metadata filters are not supported by PgVectorEmbeddingStore");
        }
        ensureSchema();
        String queryVector = vectorLiteral(request.queryEmbedding());
        int limit = Math.max(1, request.maxResults());
        List<RawRow> rows = jdbc.query(
                "SELECT id, embedding::text AS embedding_text, text, metadata::text AS metadata_text "
                        + "FROM " + table + " ORDER BY embedding <=> CAST(? AS vector) LIMIT ?",
                (rs, rowNum) -> new RawRow(
                        rs.getString("id"),
                        rs.getString("embedding_text"),
                        rs.getString("text"),
                        rs.getString("metadata_text")),
                queryVector, limit);

        List<EmbeddingMatch<TextSegment>> matches = new ArrayList<>();
        float[] query = request.queryEmbedding().vector();
        for (RawRow row : rows) {
            float[] vector = parseVector(row.embeddingText());
            double score = cosine(query, vector);
            if (score < request.minScore()) {
                continue;
            }
            Map<String, Object> metadata = parseMetadata(row.metadataText());
            TextSegment segment = TextSegment.from(
                    row.text() == null ? "" : row.text(), Metadata.from(metadata));
            matches.add(new EmbeddingMatch<>(score, row.id(), Embedding.from(vector), segment));
        }
        return new EmbeddingSearchResult<>(matches);
    }

    // ------------------------------------------------------------------ schema / SQL helpers

    private void ensureSchema() {
        if (schemaReady || !initializeSchema) {
            return;
        }
        synchronized (schemaMonitor) {
            if (schemaReady) {
                return;
            }
            try {
                if (createExtension) {
                    jdbc.execute("CREATE EXTENSION IF NOT EXISTS vector");
                }
                jdbc.execute("CREATE TABLE IF NOT EXISTS " + table + " ("
                        + "id VARCHAR(128) PRIMARY KEY, "
                        + "embedding vector NOT NULL, "
                        + "text TEXT, "
                        + "metadata JSONB NOT NULL DEFAULT '{}'::jsonb, "
                        + "created_at TIMESTAMPTZ NOT NULL DEFAULT now())");
                schemaReady = true;
            } catch (RuntimeException e) {
                throw new IllegalStateException(
                        "failed to initialize pgvector table '" + table
                                + "' (install pgvector, grant CREATE EXTENSION, or set "
                                + "ai.platform.vector-store.pgvector.initialize-schema=false): "
                                + e.getMessage(), e);
            }
        }
    }

    private String insert(Embedding embedding, TextSegment segment) {
        String id = UUID.randomUUID().toString();
        insertWithId(id, embedding, segment);
        return id;
    }

    private void insertWithId(String id, Embedding embedding, TextSegment segment) {
        jdbc.update("INSERT INTO " + table
                        + " (id, embedding, text, metadata) VALUES (?, CAST(? AS vector), ?, CAST(? AS jsonb))",
                id, vectorLiteral(embedding),
                segment == null ? "" : segment.text(),
                metadataJson(segment));
    }

    private String metadataJson(TextSegment segment) {
        if (segment == null || segment.metadata() == null) {
            return "{}";
        }
        try {
            return json.writeValueAsString(segment.metadata().toMap());
        } catch (Exception e) {
            throw new IllegalStateException("failed to serialize text segment metadata", e);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseMetadata(String jsonText) {
        if (jsonText == null || jsonText.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = json.readValue(jsonText, LinkedHashMap.class);
            return parsed == null ? Map.of() : parsed;
        } catch (Exception e) {
            throw new IllegalStateException("failed to parse pgvector metadata", e);
        }
    }

    static String vectorLiteral(Embedding embedding) {
        StringBuilder builder = new StringBuilder("[");
        float[] vector = embedding.vector();
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(vector[i]);
        }
        return builder.append(']').toString();
    }

    static float[] parseVector(String value) {
        if (value == null) {
            return new float[0];
        }
        String text = value.trim();
        if (text.startsWith("[")) {
            text = text.substring(1);
        }
        if (text.endsWith("]")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isBlank()) {
            return new float[0];
        }
        String[] parts = text.split(",");
        float[] result = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            result[i] = Float.parseFloat(parts[i].trim());
        }
        return result;
    }

    static double cosine(float[] a, float[] b) {
        if (a.length != b.length) {
            throw new IllegalArgumentException(
                    "vector dimension mismatch: " + a.length + " vs " + b.length);
        }
        double dot = 0;
        double normA = 0;
        double normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        if (normA == 0 || normB == 0) {
            return 0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    private record RawRow(String id, String embeddingText, String text, String metadataText) { }
}
