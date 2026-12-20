package com.yin.ai.platform.boot;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Registers a RedissonClient from {@code ai.platform.redis.*} when Redis is enabled.
 *
 * <p>Declared before the platform's Redis auto-configurations so that
 * {@code @ConditionalOnBean(RedissonClient.class)} sees this client. It backs off when the
 * application already supplies its own RedissonClient.</p>
 */
@AutoConfiguration(beforeName = {
        "com.yin.ai.platform.starter.AiPlatformAgentRedisAutoConfiguration",
        "com.yin.ai.platform.starter.AiPlatformAgentEventAutoConfiguration",
        "com.yin.ai.platform.starter.AiPlatformCoreAutoConfiguration"
})
@ConditionalOnClass(RedissonClient.class)
@EnableConfigurationProperties(AiPlatformRedisProperties.class)
public class AiPlatformRedisAutoConfiguration {

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnMissingBean(RedissonClient.class)
    @ConditionalOnProperty(prefix = "ai.platform.redis", name = "enabled", havingValue = "true")
    public RedissonClient aiPlatformRedissonClient(AiPlatformRedisProperties properties) {
        return Redisson.create(redissonConfig(properties));
    }

    static Config redissonConfig(AiPlatformRedisProperties properties) {
        Config config = new Config();
        SingleServerConfig server = config.useSingleServer();
        String address = properties.getUrl() != null && !properties.getUrl().isBlank()
                ? properties.getUrl().trim()
                : (properties.isSsl() ? "rediss://" : "redis://")
                + properties.getHost() + ":" + properties.getPort();
        server.setAddress(address);
        if (properties.getUsername() != null && !properties.getUsername().isBlank()) {
            server.setUsername(properties.getUsername());
        }
        if (properties.getPassword() != null && !properties.getPassword().isBlank()) {
            server.setPassword(properties.getPassword());
        }
        server.setDatabase(Math.max(0, properties.getDatabase()));
        if (properties.getClientName() != null && !properties.getClientName().isBlank()) {
            server.setClientName(properties.getClientName());
        }
        if (properties.getTimeout() != null) {
            server.setTimeout((int) Math.max(1, properties.getTimeout().toMillis()));
        }
        if (properties.getConnectTimeout() != null) {
            server.setConnectTimeout((int) Math.max(1, properties.getConnectTimeout().toMillis()));
        }
        return config;
    }
}
