package com.yin.ai.platform.boot;

import com.yin.ai.platform.adapter.runtime.persistence.RedisAgentCheckpointStore;
import com.yin.ai.platform.adapter.runtime.persistence.RedisAgentRunStore;
import com.yin.ai.platform.core.agent.checkpoint.AgentCheckpointStore;
import com.yin.ai.platform.core.agent.store.AgentRunStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Optional live Redis check. Run with {@code OPEN_PLATFORM_REDIS_URL=redis://127.0.0.1:6379}
 * to verify that the starter's Redisson client and the server's Redis-backed agent state
 * adapters are wired together. Skipped when the environment variable is absent.
 */
@EnabledIfEnvironmentVariable(named = "OPEN_PLATFORM_REDIS_URL", matches = ".+")
@SpringBootTest(
        classes = {StarterRedisIntegrationTest.TestApplication.class,
                StarterRedisIntegrationTest.TestInfrastructure.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "ai.platform.model.enabled=false",
                "ai.platform.embedding.enabled=false",
                "ai.platform.vector-store.enabled=false",
                "ai.platform.object-storage.enabled=false",
                "ai.platform.redis.enabled=true",
                "ai.platform.agent-state-store.type=redis",
                "ai.platform.agent-state-store.redis-key-prefix=it:open-platform:"
        })
class StarterRedisIntegrationTest {

    @Autowired
    private ApplicationContext applicationContext;

    @DynamicPropertySource
    static void redisUrl(DynamicPropertyRegistry registry) {
        registry.add("ai.platform.redis.url",
                () -> System.getenv("OPEN_PLATFORM_REDIS_URL"));
    }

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
    void connectsAndUsesRedisBackedAgentState() {
        RedissonClient client = applicationContext.getBean(RedissonClient.class);
        String key = "it:open-platform:ping:" + java.util.UUID.randomUUID();
        client.getBucket(key).set("pong");
        assertThat(client.getBucket(key).get()).isEqualTo("pong");
        client.getBucket(key).delete();

        assertThat(applicationContext.getBean(AgentRunStore.class))
                .isInstanceOf(RedisAgentRunStore.class);
        assertThat(applicationContext.getBean(AgentCheckpointStore.class))
                .isInstanceOf(RedisAgentCheckpointStore.class);
    }
}
