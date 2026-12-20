package com.yin.ai.platform.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings for the EmbeddingModel exposed by the starter.
 *
 * <p>{@code local-bge} runs the bundled LangChain4j BGE-small-zh model on the JVM
 * (512 dimensions, no external API/key needed). {@code openai-compatible} calls an
 * OpenAI-compatible embeddings endpoint; its API URL and optional key are configured here.</p>
 */
@ConfigurationProperties(prefix = "ai.platform.embedding")
public class AiPlatformEmbeddingProperties {

    /** Register an EmbeddingModel bean. Can be disabled when the application supplies its own. */
    private boolean enabled = true;

    /** local-bge | openai-compatible */
    private String provider = "local-bge";

    /** Full embeddings URL or a base URL ending in /v1. Required for openai-compatible. */
    private String apiUrl = "";

    /** Optional for local/hosted OpenAI-compatible services; secret when required. */
    private String apiKey = "";

    /** Required for openai-compatible providers. */
    private String model = "";

    /** Expected vector dimension; BGE-small-zh is 512. Used to validate provider responses. */
    private int dimension = 512;

    private Duration connectTimeout = Duration.ofSeconds(10);
    private Duration requestTimeout = Duration.ofSeconds(60);

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getApiUrl() { return apiUrl; }
    public void setApiUrl(String apiUrl) { this.apiUrl = apiUrl; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public int getDimension() { return dimension; }
    public void setDimension(int dimension) { this.dimension = dimension; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getRequestTimeout() { return requestTimeout; }
    public void setRequestTimeout(Duration requestTimeout) { this.requestTimeout = requestTimeout; }
}
