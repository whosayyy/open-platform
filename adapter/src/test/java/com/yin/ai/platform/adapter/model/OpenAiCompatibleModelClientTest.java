package com.yin.ai.platform.adapter.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.yin.ai.platform.core.context.ExecutionContext;
import com.yin.ai.platform.core.model.ModelEvent;
import com.yin.ai.platform.core.model.ModelMessage;
import com.yin.ai.platform.core.model.ModelOptions;
import com.yin.ai.platform.core.model.ModelRequest;
import com.yin.ai.platform.core.model.ModelResponse;
import com.yin.ai.platform.core.model.ModelRole;
import com.yin.ai.platform.core.model.ModelToolCall;
import com.yin.ai.platform.core.tool.ToolDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAiCompatibleModelClientTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> requestPath = new AtomicReference<>();
    private volatile String responseBody = "{}";
    private volatile String responseContentType = "application/json";
    private volatile boolean streamResponse;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", this::handle);
        server.start();
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void executeSendsMessagesToolSchemasAndParsesToolCalls() throws Exception {
        responseBody = """
                {
                  "model": "deepseek-flash",
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "Let me look that up.",
                      "tool_calls": [{
                        "id": "call_1",
                        "type": "function",
                        "function": {"name": "lookup", "arguments": "{\\"q\\":\\"vectors\\"}"}
                      }]
                    },
                    "finish_reason": "tool_calls"
                  }],
                  "usage": {"prompt_tokens": 10, "completion_tokens": 5, "total_tokens": 15}
                }
                """;
        ModelRequest request = new ModelRequest(
                List.of(ModelMessage.user("what is a vector?")),
                ModelOptions.defaults(),
                List.of("lookup"),
                List.of(toolDefinition()),
                Map.of());

        ModelResponse response = client().execute(request, ExecutionContext.create("trace-1"));

        assertThat(response.content()).isEqualTo("Let me look that up.");
        assertThat(response.finishReason()).isEqualTo("tool_calls");
        assertThat(response.usage().inputTokens()).isEqualTo(10);
        assertThat(response.usage().outputTokens()).isEqualTo(5);
        assertThat(response.toolCalls()).hasSize(1);
        assertThat(response.toolCalls().get(0).name()).isEqualTo("lookup");
        assertThat(response.toolCalls().get(0).arguments()).containsEntry("q", "vectors");

        JsonNode sent = JSON.readTree(requestBody.get());
        assertThat(requestPath.get()).isEqualTo("/v1/chat/completions");
        assertThat(sent.path("model").asText()).isEqualTo("deepseek-flash");
        assertThat(sent.path("stream").asBoolean()).isFalse();
        assertThat(sent.path("tools").path(0).path("function").path("name").asText())
                .isEqualTo("lookup");
        assertThat(sent.path("tools").path(0).path("function").path("parameters")
                .path("properties").has("q")).isTrue();
        assertThat(sent.path("messages").path(0).path("role").asText()).isEqualTo("user");
    }

    @Test
    void executeReplaysAssistantToolCallsAndToolResults() {
        responseBody = "{\"choices\":[{\"message\":{\"content\":\"done\"},\"finish_reason\":\"stop\"}]}";
        ModelToolCall call = new ModelToolCall("call_7", "lookup",
                Map.of("q", "memory"));
        ModelMessage assistant = new ModelMessage(ModelRole.ASSISTANT, "", null,
                Map.of("toolCalls", List.of(call)));
        ModelRequest request = new ModelRequest(
                List.of(
                        ModelMessage.user("find it"),
                        assistant,
                        ModelMessage.tool("{\"result\":\"found\"}", "lookup", "call_7")),
                ModelOptions.defaults(),
                List.of(),
                List.of(),
                Map.of());

        client().execute(request, ExecutionContext.create("trace-2"));

        JsonNode messages = readTree(requestBody.get()).path("messages");
        assertThat(messages.path(1).path("tool_calls").path(0).path("id").asText())
                .isEqualTo("call_7");
        assertThat(messages.path(1).path("tool_calls").path(0).path("function").path("name")
                .asText()).isEqualTo("lookup");
        assertThat(messages.path(2).path("tool_call_id").asText()).isEqualTo("call_7");
    }

    @Test
    void submitStreamsTextAndAccumulatesToolCallFragments() throws Exception {
        streamResponse = true;
        responseContentType = "text/event-stream";
        responseBody = """
                data: {"model":"deepseek-flash","choices":[{"delta":{"content":"Hel"}}]}

                data: {"model":"deepseek-flash","choices":[{"delta":{"content":"lo"}}]}

                data: {"model":"deepseek-flash","choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"lookup","arguments":"{\\"q\\":"}}]},"finish_reason":"tool_calls"}]}

                data: {"model":"deepseek-flash","choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\\"x\\"}"}}]}}]}

                data: [DONE]

                """;
        ModelRequest request = new ModelRequest(
                List.of(ModelMessage.user("hi")),
                ModelOptions.defaults(),
                List.of("lookup"),
                List.of(toolDefinition()),
                Map.of());
        List<ModelEvent> events = new CopyOnWriteArrayList<>();

        var call = client().submit(request, ExecutionContext.create("trace-3"), events::add);
        ModelResponse response = call.completion().toCompletableFuture()
                .get(5, TimeUnit.SECONDS);

        assertThat(events).extracting(ModelEvent::delta).containsExactly("Hel", "lo");
        assertThat(events).allMatch(event -> "text".equals(event.type()));
        assertThat(response.content()).isEqualTo("Hello");
        assertThat(response.finishReason()).isEqualTo("tool_calls");
        assertThat(response.toolCalls()).hasSize(1);
        assertThat(response.toolCalls().get(0).name()).isEqualTo("lookup");
        assertThat(response.toolCalls().get(0).arguments()).containsEntry("q", "x");

        JsonNode sent = readTree(requestBody.get());
        assertThat(sent.path("stream").asBoolean()).isTrue();
        assertThat(requestPath.get()).isEqualTo("/v1/chat/completions");
    }

    private OpenAiCompatibleModelClient client() {
        int port = server.getAddress().getPort();
        return new OpenAiCompatibleModelClient(new OpenAiCompatibleModelClient.Settings(
                "deepseek",
                "http://127.0.0.1:" + port,
                "test-key",
                "deepseek-flash",
                Duration.ofSeconds(2),
                Duration.ofSeconds(5),
                0));
    }

    private static ToolDefinition toolDefinition() {
        return new ToolDefinition(
                "lookup",
                "Look up a fact",
                "1.0.0",
                Map.of("type", "object",
                        "properties", Map.of("q", Map.of("type", "string")),
                        "required", List.of("q")),
                Set.of("test"),
                ToolDefinition.Risk.READ_ONLY);
    }

    private static JsonNode readTree(String body) {
        try {
            return JSON.readTree(body);
        } catch (Exception e) {
            throw new AssertionError("request body was not JSON: " + body, e);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        requestPath.set(exchange.getRequestURI().getPath());
        requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", responseContentType);
        if (streamResponse) {
            exchange.sendResponseHeaders(200, 0);
        } else {
            exchange.sendResponseHeaders(200, bytes.length);
        }
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
