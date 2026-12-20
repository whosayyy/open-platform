package com.yin.ai.platform.engine;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExecutionContextHolderTest {

    private ExecutionContext context(String traceId) {
        return new ExecutionContext(traceId, "session", null, null, null,
                Map.of(), "caller", "op", Instant.now(), Map.of());
    }

    @Test
    void bindsAndRestoresNestedContexts() {
        ExecutionContext outer = context("outer");
        ExecutionContext inner = context("inner");

        assertThat(ExecutionContextHolder.getOptional()).isEmpty();
        ExecutionContextHolder.runWith(outer, () -> {
            assertThat(ExecutionContextHolder.get().traceId()).isEqualTo("outer");
            ExecutionContextHolder.runWith(inner, () -> {
                assertThat(ExecutionContextHolder.get().traceId()).isEqualTo("inner");
            });
            assertThat(ExecutionContextHolder.get().traceId()).isEqualTo("outer");
        });
        assertThat(ExecutionContextHolder.getOptional()).isEmpty();
    }

    @Test
    void clearsBindingWhenRunnableThrows() {
        assertThatThrownBy(() -> ExecutionContextHolder.runWith(context("boom"), () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(ExecutionContextHolder.getOptional()).isEmpty();
        assertThatThrownBy(ExecutionContextHolder::get)
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void callWithReturnsValueAndRestores() throws Exception {
        String value = ExecutionContextHolder.runWith(context("call"),
                (java.util.concurrent.Callable<String>) () ->
                        ExecutionContextHolder.get().traceId());
        assertThat(value).isEqualTo("call");
        assertThat(ExecutionContextHolder.getOptional()).isEmpty();
    }
}
