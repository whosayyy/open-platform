package com.yin.security.util;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserContextTest {

    @Test
    void bindsForScopeAndRestoresPreviousValue() {
        assertThat(UserContext.getUser()).isNull();

        UserContext.runWith(7L, () -> {
            assertThat(UserContext.getUser()).isEqualTo(7L);
            UserContext.runWith(9L, () -> assertThat(UserContext.getUser()).isEqualTo(9L));
            assertThat(UserContext.getUser()).isEqualTo(7L);
        });

        assertThat(UserContext.getUser()).isNull();
    }

    @Test
    void restoresValueWhenTaskThrows() {
        assertThatThrownBy(() -> UserContext.callWith(11L, () -> {
            assertThat(UserContext.getUser()).isEqualTo(11L);
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(UserContext.getUser()).isNull();
    }

    @Test
    void doesNotLeakIntoThreadsCreatedInsideTheScope() throws Exception {
        AtomicReference<Long> fromChild = new AtomicReference<>(1L);
        Thread child = new Thread(() -> fromChild.set(UserContext.getUser()));
        UserContext.runWith(13L, child::start);
        child.join();
        // The context is explicitly scoped, not implicitly inherited by unrelated threads.
        assertThat(fromChild.get()).isNull();
    }
}
