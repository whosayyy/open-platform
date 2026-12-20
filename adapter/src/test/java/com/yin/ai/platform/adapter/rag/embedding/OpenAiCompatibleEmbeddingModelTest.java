package com.yin.ai.platform.adapter.rag.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAiCompatibleEmbeddingModelTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private volatile String response = "{}";
    private volatile int status = 200;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", this::handle);
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void embedsBatchAndValidatesDimension() throws Exception {
        response = """
                {"data":[
                  {"index":0,"embedding":[0.1,0.2,0.3]},
                  {"index":1,"embedding":[0.4,0.5,0.6]}
                ]}
                """;
        var model = model(3);

        var result = model.embedAll(List.of(TextSegment.from("one"), TextSegment.from("two")));

        assertThat(result.content()).hasSize(2);
        assertThat(result.content().get(0).vector()).containsExactly(0.1f, 0.2f, 0.3f);
        assertThat(result.content().get(1).vector()).containsExactly(0.4f, 0.5f, 0.6f);
        assertThat(model.dimension()).isEqualTo(3);
        assertThat(authorization.get()).isEqualTo("Bearer test-key");
        assertThat(path.get()).isEqualTo("/v1/embeddings");
        JsonNode sent = JSON.readTree(requestBody.get());
        assertThat(sent.path("model").asText()).isEqualTo("embed-test");
        assertThat(sent.path("input").size()).isEqualTo(2);
    }

    @Test
    void rejectsUnexpectedDimension() throws Exception {
        response = "{\"data\":[{\"index\":0,\"embedding\":[0.1,0.2]}]}";
        var model = model(3);

        assertThatThrownBy(() -> model.embedAll(List.of(TextSegment.from("one"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("dimension mismatch");
    }

    @Test
    void rejectsHttpErrors() throws Exception {
        response = "{\"error\":{\"message\":\"bad key\"}}";
        status = 401;
        var model = model(2);
        assertThatThrownBy(() -> model.embedAll(List.of(TextSegment.from("one"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 401");
    }

    private OpenAiCompatibleEmbeddingModel model(int dimension) {
        return new OpenAiCompatibleEmbeddingModel(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "test-key",
                "embed-test",
                dimension,
                Duration.ofSeconds(2),
                Duration.ofSeconds(5));
    }

    private void handle(HttpExchange exchange) throws IOException {
        path.set(exchange.getRequestURI().getPath());
        authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
