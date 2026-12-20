package com.yin.ai.platform.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Connection settings for the default core model provider.
 *
 * <p>Secrets (the API key) have no default and must be provided through an environment
 * variable, Spring Boot config tree / Kubernetes Secret, or another external property source.
 * For example: {@code ai.platform.model.api-key: ${DEEPSEEK_API_KEY:}}.</p>
 */
@ConfigurationProperties(prefix = "ai.platform.model")
public class AiPlatformModelProperties {

    /** Enable the OpenAI-compatible core ModelClient. Disabled unless explicitly opted in. */
    private boolean enabled = false;

    /** Provider label used in metadata/logging; DeepSeek and OpenAI use the same wire protocol. */
    private String provider = "deepseek";

    /** Base URL; both https://api.deepseek.com and a /v1 URL are accepted. */
    private String baseUrl = "https://api.deepseek.com";

    /** Secret. No default; inject from environment or Secret. */
    private String apiKey = "";

    /** Default chat model. Callers may override per request via ModelOptions.model. */
    private String model = "deepseek-flash";

    private Duration connectTimeout = Duration.ofSeconds(10);
    private Duration requestTimeout = Duration.ofSeconds(90);
    private int maxRetries = 1;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getRequestTimeout() { return requestTimeout; }
    public void setRequestTimeout(Duration requestTimeout) { this.requestTimeout = requestTimeout; }
    public int getMaxRetries() { return maxRetries; }
    public void setMaxRetries(int maxRetries) { this.maxRetries = maxRetries; }
}
