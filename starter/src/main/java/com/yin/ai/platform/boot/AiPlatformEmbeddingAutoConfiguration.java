package com.yin.ai.platform.boot;

import com.yin.ai.platform.adapter.rag.embedding.OpenAiCompatibleEmbeddingModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.bgesmallzh.BgeSmallZhEmbeddingModel;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Registers the starter's EmbeddingModel: local BGE-small-zh by default, or an
 * OpenAI-compatible embedding endpoint when {@code ai.platform.embedding.provider} is set.
 */
@AutoConfiguration
@ConditionalOnClass(EmbeddingModel.class)
@EnableConfigurationProperties(AiPlatformEmbeddingProperties.class)
public class AiPlatformEmbeddingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(EmbeddingModel.class)
    @ConditionalOnProperty(prefix = "ai.platform.embedding", name = "enabled",
            havingValue = "true", matchIfMissing = true)
    public EmbeddingModel aiPlatformEmbeddingModel(AiPlatformEmbeddingProperties properties) {
        String provider = properties.getProvider() == null
                ? "" : properties.getProvider().trim().toLowerCase(java.util.Locale.ROOT);
        return switch (provider) {
            case "local-bge", "bge", "local" -> localBge(properties);
            case "openai-compatible", "openai", "openai_compatible" -> external(properties);
            default -> throw new IllegalArgumentException(
                    "Unsupported ai.platform.embedding.provider='" + properties.getProvider()
                            + "'. Use local-bge or openai-compatible.");
        };
    }

    private static EmbeddingModel localBge(AiPlatformEmbeddingProperties properties) {
        if (properties.getDimension() > 0 && properties.getDimension() != 512) {
            throw new IllegalArgumentException(
                    "local-bge produces 512-dimensional vectors; set "
                            + "ai.platform.embedding.dimension=512 or switch provider.");
        }
        return new BgeSmallZhEmbeddingModel();
    }

    private static EmbeddingModel external(AiPlatformEmbeddingProperties properties) {
        if (properties.getApiUrl() == null || properties.getApiUrl().isBlank()) {
            throw new IllegalArgumentException(
                    "ai.platform.embedding.api-url is required for provider=openai-compatible");
        }
        if (properties.getModel() == null || properties.getModel().isBlank()) {
            throw new IllegalArgumentException(
                    "ai.platform.embedding.model is required for provider=openai-compatible");
        }
        return new OpenAiCompatibleEmbeddingModel(
                properties.getApiUrl(),
                properties.getApiKey(),
                properties.getModel(),
                properties.getDimension(),
                properties.getConnectTimeout(),
                properties.getRequestTimeout());
    }
}
