package com.yin.ai.platform.boot;

import com.yin.ai.platform.adapter.model.OpenAiCompatibleModelClient;
import com.yin.ai.platform.core.model.ModelClient;
import com.yin.ai.platform.starter.AiPlatformCoreAutoConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Registers the starter's core {@link ModelClient} for DeepSeek/OpenAI-compatible chat
 * completions. It is deliberately declared before {@code AiPlatformCoreAutoConfiguration} so
 * that the core AgentRuntime and quickstart Agent facade can be created from it.
 */
@AutoConfiguration(before = AiPlatformCoreAutoConfiguration.class)
@ConditionalOnClass(ModelClient.class)
@EnableConfigurationProperties(AiPlatformModelProperties.class)
public class AiPlatformModelAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(AiPlatformModelAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(ModelClient.class)
    @ConditionalOnProperty(prefix = "ai.platform.model", name = "enabled", havingValue = "true")
    public ModelClient aiPlatformModelClient(AiPlatformModelProperties properties) {
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            log.warn("[OPEN-PLATFORM] ai.platform.model.enabled=true but ai.platform.model.api-key "
                    + "is blank. Inject it from an environment variable or Secret; provider "
                    + "requests will likely be rejected until it is supplied.");
        }
        log.info("[OPEN-PLATFORM] model client: provider={} model={}",
                properties.getProvider(), properties.getModel());
        return new OpenAiCompatibleModelClient(new OpenAiCompatibleModelClient.Settings(
                properties.getProvider(),
                properties.getBaseUrl(),
                properties.getApiKey(),
                properties.getModel(),
                properties.getConnectTimeout(),
                properties.getRequestTimeout(),
                properties.getMaxRetries()));
    }
}
