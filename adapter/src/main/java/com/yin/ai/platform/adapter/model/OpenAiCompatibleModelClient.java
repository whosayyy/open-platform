package com.yin.ai.platform.adapter.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yin.ai.platform.core.context.ExecutionContext;
import com.yin.ai.platform.core.model.ModelCall;
import com.yin.ai.platform.core.model.ModelClient;
import com.yin.ai.platform.core.model.ModelEvent;
import com.yin.ai.platform.core.model.ModelEventListener;
import com.yin.ai.platform.core.model.ModelMessage;
import com.yin.ai.platform.core.model.ModelRequest;
import com.yin.ai.platform.core.model.ModelResponse;
import com.yin.ai.platform.core.model.ModelRole;
import com.yin.ai.platform.core.model.ModelToolCall;
import com.yin.ai.platform.core.model.ModelUsage;
import com.yin.ai.platform.core.tool.ToolDefinition;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * Core {@link ModelClient} implementation for OpenAI-compatible chat-completions APIs
 * (DeepSeek, OpenAI and compatible gateways).
 *
 * <p>Unlike the legacy gateway adapter, this client returns tool calls to the caller and
 * never executes platform tools itself. That is the contract expected by the core
 * ReAct/Plan patterns, which execute tools and feed results back as {@code role=tool} messages.
 * Tool definitions come from {@link ModelRequest#toolDefinitions()} so parameter schemas are
 * sent verbatim to the provider.</p>
 *
 * <p>Secrets are supplied by the caller; this class never logs request payloads, headers or
 * API keys.</p>
 */
public final class OpenAiCompatibleModelClient implements ModelClient {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Settings settings;
    private final HttpClient http;

    public OpenAiCompatibleModelClient(Settings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.http = HttpClient.newBuilder()
                .connectTimeout(settings.connectTimeout())
                .build();
    }

    @Override
    public ModelResponse execute(ModelRequest request, ExecutionContext context) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(context, "context");
        context.cancellationToken().throwIfCancellationRequested();

        String body = writeJson(createPayload(request, false));
        RuntimeException lastFailure = null;
        int attempts = Math.max(1, settings.maxRetries() + 1);
        for (int attempt = 1; attempt <= attempts; attempt++) {
            context.cancellationToken().throwIfCancellationRequested();
            try {
                HttpResponse<String> response = http.send(httpRequest(body, false),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() >= 400) {
                    throw new ProviderHttpException(response.statusCode(),
                            truncate(response.body()));
                }
                return parseResponse(JSON.readTree(response.body()), settings.model(),
                        settings.provider());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("model call interrupted", e);
            } catch (ProviderHttpException e) {
                lastFailure = e;
                if (!e.retryable() || attempt == attempts) {
                    throw e;
                }
            } catch (HttpTimeoutException e) {
                lastFailure = new IllegalStateException("model provider request timed out: "
                        + e.getMessage(), e);
                if (attempt == attempts) {
                    throw lastFailure;
                }
            } catch (IOException e) {
                lastFailure = new IllegalStateException("model provider call failed: "
                        + e.getMessage(), e);
                if (attempt == attempts) {
                    throw lastFailure;
                }
            }
            sleepBeforeRetry(attempt, context);
        }
        throw lastFailure != null ? lastFailure
                : new IllegalStateException("model call failed without a recorded error");
    }

    @Override
    public ModelCall submit(ModelRequest request, ExecutionContext context,
                            ModelEventListener listener) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(context, "context");
        context.cancellationToken().throwIfCancellationRequested();
        ModelEventListener events = listener == null ? ModelEventListener.NOOP : listener;

        CompletableFuture<ModelResponse> completion = new CompletableFuture<>();
        AtomicBoolean cancelled = new AtomicBoolean(false);
        String body = writeJson(createPayload(request, true));
        HttpRequest httpRequest = httpRequest(body, true);

        CompletableFuture<HttpResponse<Stream<String>>> responseFuture =
                http.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofLines());

        responseFuture.whenComplete((response, failure) -> {
            if (failure != null) {
                if (cancelled.get()) {
                    completion.completeExceptionally(new CancellationException("model call cancelled"));
                } else {
                    completion.completeExceptionally(new IllegalStateException(
                            "model stream failed: " + failure.getMessage(), failure));
                }
                return;
            }
            if (response.statusCode() >= 400) {
                String errorBody = readErrorBody(response.body());
                completion.completeExceptionally(new ProviderHttpException(
                        response.statusCode(), truncate(errorBody)));
                return;
            }
            Thread.ofVirtual().name("model-stream-reader-", 0).start(() ->
                    readStream(response, events, context, completion, cancelled));
        });

        return new ModelCall() {
            @Override
            public CompletionStage<ModelResponse> completion() {
                return completion;
            }

            @Override
            public boolean cancel() {
                cancelled.set(true);
                responseFuture.cancel(true);
                return completion.completeExceptionally(
                        new CancellationException("model call cancelled"));
            }
        };
    }

    // ------------------------------------------------------------------ streaming

    private void readStream(HttpResponse<Stream<String>> response, ModelEventListener listener,
                            ExecutionContext context, CompletableFuture<ModelResponse> completion,
                            AtomicBoolean cancelled) {
        StringBuilder content = new StringBuilder();
        Map<Integer, ToolCallAccumulator> toolCalls = new TreeMap<>();
        String finishReason = "stop";
        String responseModel = settings.model();
        ModelUsage usage = ModelUsage.empty();
        try (Stream<String> lines = response.body()) {
            boolean sawSse = false;
            for (var iterator = lines.iterator(); iterator.hasNext(); ) {
                if (cancelled.get()) {
                    completion.completeExceptionally(new CancellationException("model call cancelled"));
                    return;
                }
                context.cancellationToken().throwIfCancellationRequested();
                String line = iterator.next();
                if (line == null) {
                    continue;
                }
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                    continue;
                }
                if (!trimmed.startsWith("data:")) {
                    // Some proxies ignore stream=true and return one JSON document.
                    if (!sawSse && trimmed.startsWith("{")) {
                        ModelResponse whole = parseResponse(JSON.readTree(trimmed), settings.model(),
                                settings.provider());
                        if (!whole.content().isEmpty()) {
                            listener.onEvent(new ModelEvent("text", whole.content(),
                                    eventMetadata(whole.metadata())));
                        }
                        completion.complete(whole);
                        return;
                    }
                    continue;
                }
                sawSse = true;
                String data = trimmed.substring("data:".length()).trim();
                if ("[DONE]".equals(data)) {
                    break;
                }
                if (data.isEmpty()) {
                    continue;
                }
                JsonNode chunk = JSON.readTree(data);
                if (chunk.hasNonNull("error")) {
                    throw new IllegalStateException("model provider stream error: "
                            + truncate(chunk.path("error").toString()));
                }
                if (chunk.hasNonNull("model")) {
                    responseModel = chunk.path("model").asText(responseModel);
                }
                if (chunk.has("usage") && !chunk.get("usage").isNull()) {
                    usage = parseUsage(chunk.get("usage"));
                }
                for (JsonNode choice : chunk.path("choices")) {
                    if (choice.hasNonNull("finish_reason")) {
                        finishReason = choice.path("finish_reason").asText(finishReason);
                    }
                    JsonNode delta = choice.path("delta");
                    String text = delta.path("content").isTextual()
                            ? delta.path("content").asText() : "";
                    if (!text.isEmpty()) {
                        content.append(text);
                        try {
                            listener.onEvent(new ModelEvent("text", text,
                                    Map.of("provider", settings.provider(),
                                            "model", responseModel)));
                        } catch (RuntimeException ignored) {
                            // Observers must not abort an in-flight model call.
                        }
                    }
                    collectToolCallDeltas(delta.path("tool_calls"), toolCalls);
                }
            }
            List<ModelToolCall> parsedTools = parseAccumulatedToolCalls(toolCalls);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("provider", settings.provider());
            metadata.put("model", responseModel);
            metadata.put("streaming", true);
            ModelResponse result = new ModelResponse(content.toString(), finishReason, usage,
                    metadata, parsedTools);
            completion.complete(result);
        } catch (CancellationException e) {
            completion.completeExceptionally(e);
        } catch (Exception e) {
            completion.completeExceptionally(new IllegalStateException(
                    "model stream failed: " + e.getMessage(), e));
        }
    }

    private static void collectToolCallDeltas(JsonNode calls,
                                              Map<Integer, ToolCallAccumulator> accumulators) {
        if (calls == null || !calls.isArray()) {
            return;
        }
        for (JsonNode call : calls) {
            int index = call.path("index").asInt(0);
            ToolCallAccumulator accumulator = accumulators.computeIfAbsent(index,
                    ignored -> new ToolCallAccumulator());
            if (call.hasNonNull("id")) {
                accumulator.id = call.path("id").asText();
            }
            JsonNode function = call.path("function");
            if (function.hasNonNull("name")) {
                accumulator.name = function.path("name").asText();
            }
            if (function.hasNonNull("arguments")) {
                accumulator.arguments.append(function.path("arguments").asText());
            }
        }
    }

    private static List<ModelToolCall> parseAccumulatedToolCalls(
            Map<Integer, ToolCallAccumulator> accumulators) {
        List<ModelToolCall> result = new ArrayList<>();
        for (ToolCallAccumulator accumulator : accumulators.values()) {
            if (accumulator.name == null || accumulator.name.isBlank()) {
                continue;
            }
            result.add(new ModelToolCall(
                    accumulator.id == null || accumulator.id.isBlank()
                            ? "call-" + result.size() : accumulator.id,
                    accumulator.name,
                    parseArguments(accumulator.arguments.toString())));
        }
        return result;
    }

    private static final class ToolCallAccumulator {
        private String id;
        private String name;
        private final StringBuilder arguments = new StringBuilder();
    }

    // ------------------------------------------------------------------ request / response

    private ObjectNode createPayload(ModelRequest request, boolean stream) {
        ObjectNode payload = JSON.createObjectNode();
        String model = request.options().model() == null || request.options().model().isBlank()
                ? settings.model() : request.options().model();
        payload.put("model", model);
        payload.put("stream", stream);
        payload.set("messages", toMessages(request.messages()));
        if (request.options().temperature() != null) {
            payload.put("temperature", request.options().temperature());
        }
        if (request.options().maxOutputTokens() != null) {
            payload.put("max_tokens", request.options().maxOutputTokens());
        }
        if (request.hasToolDefinitions()) {
            payload.set("tools", toTools(request.toolDefinitions()));
        } else if (!request.allowedTools().isEmpty()) {
            payload.set("tools", toToolsByName(request.allowedTools()));
        }
        return payload;
    }

    private static ArrayNode toMessages(List<ModelMessage> messages) {
        ArrayNode array = JSON.createArrayNode();
        for (ModelMessage message : messages) {
            ObjectNode node = array.addObject();
            node.put("role", message.role().name().toLowerCase(java.util.Locale.ROOT));
            if (message.role() == ModelRole.ASSISTANT) {
                appendToolCalls(node, message);
                String content = message.content() == null ? "" : message.content();
                if (!content.isEmpty()) {
                    node.put("content", content);
                } else if (node.has("tool_calls")) {
                    node.putNull("content");
                } else {
                    node.put("content", "");
                }
            } else {
                node.put("content", message.content() == null ? "" : message.content());
                if (message.role() == ModelRole.TOOL) {
                    if (message.name() != null && !message.name().isBlank()) {
                        node.put("name", message.name());
                    }
                    Object toolCallId = message.metadata().get("toolCallId");
                    if (toolCallId != null) {
                        node.put("tool_call_id", toolCallId.toString());
                    }
                }
            }
        }
        return array;
    }

    private static void appendToolCalls(ObjectNode node, ModelMessage message) {
        Object raw = message.metadata().get("toolCalls");
        if (!(raw instanceof List<?> calls) || calls.isEmpty()) {
            return;
        }
        ArrayNode toolCalls = node.putArray("tool_calls");
        int index = 0;
        for (Object item : calls) {
            if (!(item instanceof ModelToolCall call)) {
                continue;
            }
            ObjectNode entry = toolCalls.addObject();
            entry.put("id", call.id() == null || call.id().isBlank()
                    ? "call-" + index++ : call.id());
            entry.put("type", "function");
            ObjectNode function = entry.putObject("function");
            function.put("name", call.name());
            function.put("arguments", writeJson(call.arguments() == null
                    ? Map.of() : call.arguments()));
        }
    }

    private static ArrayNode toTools(List<ToolDefinition> definitions) {
        ArrayNode array = JSON.createArrayNode();
        for (ToolDefinition definition : definitions) {
            ObjectNode wrapper = array.addObject();
            wrapper.put("type", "function");
            ObjectNode function = wrapper.putObject("function");
            function.put("name", definition.name());
            function.put("description", definition.description());
            ObjectNode schema = function.putObject("parameters");
            if (definition.inputSchema() != null && !definition.inputSchema().isEmpty()) {
                schema.setAll((ObjectNode) JSON.valueToTree(definition.inputSchema()));
            } else {
                schema.put("type", "object");
                schema.putObject("properties");
            }
        }
        return array;
    }

    private static ArrayNode toToolsByName(List<String> names) {
        ArrayNode array = JSON.createArrayNode();
        for (String name : names) {
            ObjectNode wrapper = array.addObject();
            wrapper.put("type", "function");
            ObjectNode function = wrapper.putObject("function");
            function.put("name", name);
            function.put("description", "Platform tool: " + name);
            ObjectNode schema = function.putObject("parameters");
            schema.put("type", "object");
            schema.putObject("properties");
        }
        return array;
    }

    private static ModelResponse parseResponse(JsonNode root, String fallbackModel,
                                              String provider) {
        if (root.hasNonNull("error")) {
            throw new IllegalStateException("model provider error: "
                    + truncate(root.path("error").toString()));
        }
        JsonNode choice = root.path("choices").path(0);
        JsonNode message = choice.path("message");
        String content = message.path("content").isTextual()
                ? message.path("content").asText() : "";
        String finishReason = choice.path("finish_reason").asText("stop");
        List<ModelToolCall> toolCalls = new ArrayList<>();
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode function = call.path("function");
            String name = function.path("name").asText("");
            if (name.isBlank()) {
                continue;
            }
            String arguments = function.path("arguments").isTextual()
                    ? function.path("arguments").asText() : "{}";
            toolCalls.add(new ModelToolCall(
                    call.path("id").asText("call-" + toolCalls.size()),
                    name,
                    parseArguments(arguments)));
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("provider", provider);
        metadata.put("model", root.path("model").asText(fallbackModel));
        return new ModelResponse(content, finishReason, parseUsage(root.path("usage")),
                metadata, toolCalls);
    }

    private static ModelUsage parseUsage(JsonNode usage) {
        if (usage == null || usage.isMissingNode() || usage.isNull()) {
            return ModelUsage.empty();
        }
        long input = firstLong(usage, "prompt_tokens", "input_tokens");
        long output = firstLong(usage, "completion_tokens", "output_tokens");
        long total = firstLong(usage, "total_tokens");
        return new ModelUsage(input, output, total > 0 ? total : input + output);
    }

    private static long firstLong(JsonNode node, String... names) {
        for (String name : names) {
            if (node.hasNonNull(name) && node.get(name).isNumber()) {
                return node.get(name).asLong();
            }
        }
        return 0;
    }

    private static Map<String, Object> parseArguments(String arguments) {
        if (arguments == null || arguments.isBlank()) {
            return Map.of();
        }
        try {
            return JSON.readValue(arguments, new com.fasterxml.jackson.core.type.TypeReference<>() { });
        } catch (Exception e) {
            return Map.of("_raw", arguments);
        }
    }

    private static String readErrorBody(Stream<String> body) {
        StringBuilder error = new StringBuilder();
        try (body) {
            body.limit(20).forEach(line -> {
                if (error.length() < 1000) {
                    error.append(line).append('\n');
                }
            });
        } catch (Exception ignored) {
            // Best effort only.
        }
        return error.toString();
    }

    private HttpRequest httpRequest(String body, boolean stream) {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint()))
                .timeout(settings.requestTimeout())
                .header("Content-Type", "application/json")
                .header("Accept", stream ? "text/event-stream" : "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (settings.apiKey() != null && !settings.apiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + settings.apiKey());
        }
        return builder.build();
    }

    private String endpoint() {
        String base = settings.baseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        return base.endsWith("/v1") ? base + "/chat/completions"
                : base + "/v1/chat/completions";
    }

    private void sleepBeforeRetry(int attempt, ExecutionContext context) {
        try {
            Thread.sleep(250L * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("model retry interrupted", e);
        }
        context.cancellationToken().throwIfCancellationRequested();
    }

    private static Map<String, Object> eventMetadata(Map<String, Object> metadata) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (metadata != null) {
            copy.putAll(metadata);
        }
        return copy;
    }

    private static String writeJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("failed to serialize model request", e);
        }
    }

    private static String truncate(String body) {
        if (body == null) {
            return "";
        }
        return body.length() <= 1000 ? body : body.substring(0, 1000) + "...";
    }

    /** Immutable provider settings supplied by the starter auto-configuration. */
    public record Settings(
            String provider,
            String baseUrl,
            String apiKey,
            String model,
            Duration connectTimeout,
            Duration requestTimeout,
            int maxRetries
    ) {
        public Settings {
            provider = provider == null || provider.isBlank() ? "openai-compatible" : provider;
            if (baseUrl == null || baseUrl.isBlank()) {
                throw new IllegalArgumentException("model baseUrl must not be blank");
            }
            if (model == null || model.isBlank()) {
                throw new IllegalArgumentException("model name must not be blank");
            }
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(10) : connectTimeout;
            requestTimeout = requestTimeout == null ? Duration.ofSeconds(90) : requestTimeout;
            if (connectTimeout.isNegative() || connectTimeout.isZero()) {
                throw new IllegalArgumentException("connectTimeout must be positive");
            }
            if (requestTimeout.isNegative() || requestTimeout.isZero()) {
                throw new IllegalArgumentException("requestTimeout must be positive");
            }
            if (maxRetries < 0) {
                throw new IllegalArgumentException("maxRetries must not be negative");
            }
        }
    }

    private static final class ProviderHttpException extends RuntimeException {
        private final int status;

        private ProviderHttpException(int status, String body) {
            super("model provider returned HTTP " + status + ": " + body);
            this.status = status;
        }

        private boolean retryable() {
            return status == 408 || status == 429 || status >= 500;
        }
    }
}
