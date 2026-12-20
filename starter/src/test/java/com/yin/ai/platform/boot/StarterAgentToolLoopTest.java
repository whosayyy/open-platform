package com.yin.ai.platform.boot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.yin.ai.platform.core.tool.Tool;
import com.yin.ai.platform.core.tool.ToolDefinition;
import com.yin.ai.platform.core.tool.ToolInput;
import com.yin.ai.platform.core.tool.ToolRegistry;
import com.yin.ai.platform.core.tool.ToolResult;
import com.yin.ai.platform.quickstart.Agent;
import com.yin.ai.platform.quickstart.Result;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * End-to-end core agent test with the starter: real auto-configuration + real OpenAI-compatible
 * HTTP transport against a deterministic local server + core ReAct tool execution.
 */
@SpringBootTest(
        classes = {StarterAgentToolLoopTest.TestApplication.class,
                StarterAgentToolLoopTest.TestInfrastructure.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "ai.platform.model.enabled=true",
                "ai.platform.model.api-key=test-key",
                "ai.platform.model.base-url=http://127.0.0.1:0",
                "ai.platform.embedding.enabled=false",
                "ai.platform.vector-store.enabled=false",
                "ai.platform.object-storage.enabled=false",
                "ai.platform.redis.enabled=false"
        })
class StarterAgentToolLoopTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpServer SERVER;
    private static final AtomicInteger REQUESTS = new AtomicInteger();
    private static final AtomicReference<String> SECOND_REQUEST_BODY = new AtomicReference<>();

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            SERVER.createContext("/v1/chat/completions", StarterAgentToolLoopTest::handle);
            SERVER.start();
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void modelBaseUrl(DynamicPropertyRegistry registry) {
        registry.add("ai.platform.model.base-url",
                () -> "http://127.0.0.1:" + SERVER.getAddress().getPort());
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    @BeforeEach
    void resetServerState() {
        REQUESTS.set(0);
        SECOND_REQUEST_BODY.set(null);
    }

    @Autowired
    private ToolRegistry toolRegistry;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApplication {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestInfrastructure {
        @Bean
        DataSource dataSource() {
            return mock(DataSource.class);
        }
    }

    @Test
    void runsCoreReActLoopAndFeedsToolResultBackToTheModel() {
        toolRegistry.register(echoTool());
        Agent agent = Agent.of("tool-loop-test")
                .prompt("Use the echo tool and then answer.")
                .tools(toolRegistry)
                .build();

        Result result = agent.run("say hello");

        assertThat(result.ok()).as("agent result: %s", result.error()).isTrue();
        assertThat(result.text()).isEqualTo("final:echo:hello");
        assertThat(REQUESTS.get()).isEqualTo(2);
        JsonNode second = readJson(SECOND_REQUEST_BODY.get());
        assertThat(second.path("messages").toString()).contains("tool").contains("call_test");
    }

    private static Tool echoTool() {
        return new Tool() {
            @Override
            public ToolDefinition definition() {
                return new ToolDefinition("echo", "Echo text back", "1.0.0",
                        Map.of("type", "object",
                                "properties", Map.of("text", Map.of("type", "string")),
                                "required", java.util.List.of("text")),
                        Set.of("test"), ToolDefinition.Risk.READ_ONLY);
            }

            @Override
            public ToolResult execute(ToolInput input) {
                Object text = input.parameters().get("text");
                return ToolResult.success("echo:" + text);
            }
        };
    }

    private static void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        int call = REQUESTS.incrementAndGet();
        String response;
        if (call == 1) {
            response = """
                    {"model":"deepseek-flash","choices":[{"message":{"role":"assistant","content":"",
                    "tool_calls":[{"id":"call_test","type":"function",
                    "function":{"name":"echo","arguments":"{\\"text\\":\\"hello\\"}"}}]},
                    "finish_reason":"tool_calls"}],"usage":{"prompt_tokens":5,"completion_tokens":2,"total_tokens":7}}
                    """;
        } else {
            SECOND_REQUEST_BODY.set(body);
            response = """
                    {"model":"deepseek-flash","choices":[{"message":{"role":"assistant",
                    "content":"final:echo:hello"},"finish_reason":"stop"}],
                    "usage":{"prompt_tokens":8,"completion_tokens":3,"total_tokens":11}}
                    """;
        }
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static JsonNode readJson(String body) {
        try {
            return JSON.readTree(body);
        } catch (Exception e) {
            throw new AssertionError("invalid request JSON: " + body, e);
        }
    }
}
