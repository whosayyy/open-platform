package com.yin.ai.platform.adapter.rag.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.output.Response;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * OpenAI-compatible embeddings client for providers such as DashScope, OpenAI-compatible gateways,
 * or a local vLLM/TEI server.
 *
 * <p>The configured {@code apiUrl} may be either the complete endpoint ending in
 * {@code /embeddings}, or a base URL ending in {@code /v1}.</p>
 */
public final class OpenAiCompatibleEmbeddingModel implements EmbeddingModel {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int BATCH_SIZE = 32;

    private final String endpoint;
    private final String apiKey;
    private final String model;
    private final int configuredDimension;
    private final Duration requestTimeout;
    private final HttpClient http;

    public OpenAiCompatibleEmbeddingModel(String apiUrl, String apiKey, String model,
                                          int dimension, Duration connectTimeout,
                                          Duration requestTimeout) {
        if (apiUrl == null || apiUrl.isBlank()) {
            throw new IllegalArgumentException("embedding apiUrl must not be blank");
        }
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("embedding model must not be blank");
        }
        this.endpoint = resolveEndpoint(apiUrl);
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model;
        this.configuredDimension = Math.max(0, dimension);
        this.requestTimeout = requestTimeout == null ? Duration.ofSeconds(60) : requestTimeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(connectTimeout == null ? Duration.ofSeconds(10) : connectTimeout)
                .build();
    }

    @Override
    public Response<List<Embedding>> embedAll(List<TextSegment> segments) {
        Objects.requireNonNull(segments, "segments");
        if (segments.isEmpty()) {
            return Response.from(List.of());
        }
        List<Embedding> results = new ArrayList<>(segments.size());
        for (int from = 0; from < segments.size(); from += BATCH_SIZE) {
            int to = Math.min(segments.size(), from + BATCH_SIZE);
            results.addAll(embedBatch(segments.subList(from, to)));
        }
        return Response.from(results);
    }

    @Override
    public int dimension() {
        if (configuredDimension > 0) {
            return configuredDimension;
        }
        return EmbeddingModel.super.dimension();
    }

    private List<Embedding> embedBatch(List<TextSegment> segments) {
        try {
            ObjectNode payload = JSON.createObjectNode();
            payload.put("model", model);
            ArrayNode inputs = payload.putArray("input");
            for (TextSegment segment : segments) {
                inputs.add(segment.text());
            }
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(payload)));
            if (!apiKey.isBlank()) {
                requestBuilder.header("Authorization", "Bearer " + apiKey);
            }
            HttpResponse<String> response = http.send(requestBuilder.build(),
                    HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("embedding provider returned HTTP "
                        + response.statusCode() + ": " + truncate(response.body()));
            }
            return parse(response.body(), segments.size());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("embedding call interrupted", e);
        } catch (IOException e) {
            throw new IllegalStateException("embedding call failed: " + e.getMessage(), e);
        }
    }

    private List<Embedding> parse(String body, int expected) throws IOException {
        JsonNode root = JSON.readTree(body);
        if (root.hasNonNull("error")) {
            throw new IllegalStateException("embedding provider error: "
                    + truncate(root.path("error").toString()));
        }
        JsonNode data = root.path("data");
        if (!data.isArray() || data.size() != expected) {
            throw new IllegalStateException("embedding provider returned " + data.size()
                    + " vectors for " + expected + " inputs");
        }
        List<Embedding> embeddings = new ArrayList<>(expected);
        for (int i = 0; i < expected; i++) {
            JsonNode item = data.get(i);
            JsonNode vector = item.path("embedding");
            if (!vector.isArray()) {
                throw new IllegalStateException("embedding provider response lacks vector data");
            }
            float[] values = new float[vector.size()];
            for (int j = 0; j < values.length; j++) {
                values[j] = (float) vector.get(j).asDouble();
            }
            if (configuredDimension > 0 && values.length != configuredDimension) {
                throw new IllegalStateException("embedding dimension mismatch: configured "
                        + configuredDimension + " but provider returned " + values.length);
            }
            embeddings.add(Embedding.from(values));
        }
        return embeddings;
    }

    private static String resolveEndpoint(String apiUrl) {
        String base = apiUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/embeddings")) {
            return base;
        }
        return base.endsWith("/v1") ? base + "/embeddings" : base + "/v1/embeddings";
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 1000 ? value : value.substring(0, 1000) + "...";
    }
}
