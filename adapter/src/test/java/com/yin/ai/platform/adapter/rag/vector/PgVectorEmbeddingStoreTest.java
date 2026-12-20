package com.yin.ai.platform.adapter.rag.vector;

import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.document.Metadata;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PgVectorEmbeddingStoreTest {

    @Test
    void formatsAndParsesVectorLiterals() {
        Embedding embedding = Embedding.from(new float[]{0.25f, -0.5f, 1.0f});
        String literal = PgVectorEmbeddingStore.vectorLiteral(embedding);
        assertThat(literal).isEqualTo("[0.25,-0.5,1.0]");
        assertThat(PgVectorEmbeddingStore.parseVector(literal))
                .containsExactly(0.25f, -0.5f, 1.0f);
        assertThat(PgVectorEmbeddingStore.parseVector(" [0.25, -0.5, 1.0] ")).hasSize(3);
    }

    @Test
    void computesCosineSimilarity() {
        assertThat(PgVectorEmbeddingStore.cosine(new float[]{1, 0}, new float[]{1, 0}))
                .isEqualTo(1.0);
        assertThat(PgVectorEmbeddingStore.cosine(new float[]{1, 0}, new float[]{0, 1}))
                .isEqualTo(0.0);
        assertThat(PgVectorEmbeddingStore.cosine(new float[]{1, 0}, new float[]{-1, 0}))
                .isEqualTo(-1.0);
    }

    @Test
    void rejectsUnsafeTableNames() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        assertThatThrownBy(() -> new PgVectorEmbeddingStore(
                jdbc, mapper, "ai_vector_store; DROP TABLE users", true, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new PgVectorEmbeddingStore(
                jdbc, mapper, "public.ai_vector_store", true, true)).isNotNull();
    }

    @Test
    void metadataFromProviderJsonRoundTripsIntoTextSegmentMetadata() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        @SuppressWarnings("unchecked")
        var values = (java.util.Map<String, Object>) mapper.readValue(
                "{\"docId\":\"doc-1\",\"chunkIndex\":2,\"score\":0.75}",
                java.util.LinkedHashMap.class);
        Metadata metadata = Metadata.from(values);
        assertThat(metadata.getString("docId")).isEqualTo("doc-1");
        assertThat(metadata.toMap().get("chunkIndex").toString()).isEqualTo("2");
    }
}
