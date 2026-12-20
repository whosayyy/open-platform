package com.yin.ai.platform.boot;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Redis connection settings for the platform's Redisson-backed run state, cache and memory
 * adapters.
 *
 * <p>Disabled by default so the in-memory run state remains the zero-config development path.
 * When enabled, the starter registers a RedissonClient unless the application already provides
 * one. A password (and optional username) is never defaulted; inject it from an environment
 * variable or Secret.</p>
 */
@ConfigurationProperties(prefix = "ai.platform.redis")
public class AiPlatformRedisProperties {

    private boolean enabled = false;

    /** Optional full Redis URL (redis:// or rediss://). When set it takes precedence over host/port. */
    private String url = "";

    private String host = "localhost";
    private int port = 6379;

    /** Optional ACL username. */
    private String username = "";

    /** Optional password. Secret; inject from environment or Secret. */
    private String password = "";

    private int database = 0;
    private boolean ssl = false;

    /** Optional client name for observability; leave blank to skip. */
    private String clientName = "open-platform";

    private Duration timeout = Duration.ofSeconds(3);
    private Duration connectTimeout = Duration.ofSeconds(10);

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; }
    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public int getDatabase() { return database; }
    public void setDatabase(int database) { this.database = database; }
    public boolean isSsl() { return ssl; }
    public void setSsl(boolean ssl) { this.ssl = ssl; }
    public String getClientName() { return clientName; }
    public void setClientName(String clientName) { this.clientName = clientName; }
    public Duration getTimeout() { return timeout; }
    public void setTimeout(Duration timeout) { this.timeout = timeout; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
}
