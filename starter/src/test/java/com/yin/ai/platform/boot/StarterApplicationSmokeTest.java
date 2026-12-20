package com.yin.ai.platform.boot;

import com.yin.ai.platform.adapter.model.OpenAiCompatibleModelClient;
import com.yin.ai.platform.core.agent.AgentRuntime;
import com.yin.ai.platform.core.model.ModelClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Boots a real {@code @EnableAutoConfiguration} context with the starter on the classpath.
 * This catches auto-configuration import and ordering problems that a hand-assembled
 * ApplicationContextRunner would miss.
 */
@SpringBootTest(
        classes = {StarterApplicationSmokeTest.TestApplication.class,
                StarterApplicationSmokeTest.TestInfrastructure.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "ai.platform.model.enabled=true",
                "ai.platform.model.api-key=test-key",
                "ai.platform.embedding.enabled=false",
                "ai.platform.vector-store.enabled=false",
                "ai.platform.object-storage.enabled=false",
                "ai.platform.redis.enabled=false"
        })
class StarterApplicationSmokeTest {

    @Autowired
    private ApplicationContext applicationContext;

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
    void starterBootsWithCoreRuntimeAndModelClient() {
        assertThat(applicationContext.getBean(ModelClient.class))
                .isInstanceOf(OpenAiCompatibleModelClient.class);
        assertThat(applicationContext.getBean(AgentRuntime.class)).isNotNull();
        assertThat(applicationContext.getBean(AiPlatformModelProperties.class).getModel())
                .isEqualTo("deepseek-flash");
    }
}
