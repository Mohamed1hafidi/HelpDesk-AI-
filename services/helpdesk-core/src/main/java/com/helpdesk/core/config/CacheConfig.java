package com.helpdesk.core.config;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.support.NoOpCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;

/**
 * Redis Cache-Aside configuration for low-volatility reference data.
 *
 * <p>When Redis is unreachable the {@link CacheErrorHandler} logs the failure and lets the
 * call proceed against the database, so caching never becomes a hard dependency.</p>
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    public static final String CATEGORIES_CACHE = "categories";

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    private final Duration categoriesTtl;

    public CacheConfig(@Value("${app.cache.categories-ttl:10m}") Duration categoriesTtl) {
        this.categoriesTtl = categoriesTtl;
    }

    @Bean
    @ConditionalOnProperty(name = "app.cache.enabled", havingValue = "true", matchIfMissing = true)
    public CacheManager redisCacheManager(RedisConnectionFactory connectionFactory) {
        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
            .prefixCacheNameWith("helpdesk:cache:")
            .disableCachingNullValues()
            .entryTtl(categoriesTtl);

        return RedisCacheManager.builder(connectionFactory)
            .cacheDefaults(defaults)
            .withCacheConfiguration(CATEGORIES_CACHE, defaults.entryTtl(categoriesTtl))
            .build();
    }

    @Bean
    @ConditionalOnProperty(name = "app.cache.enabled", havingValue = "false")
    public CacheManager noOpCacheManager() {
        return new NoOpCacheManager();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                logDegraded("GET", cache, key, exception);
            }

            @Override
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                logDegraded("PUT", cache, key, exception);
            }

            @Override
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                logDegraded("EVICT", cache, key, exception);
            }

            @Override
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                logDegraded("CLEAR", cache, null, exception);
            }
        };
    }

    private void logDegraded(String operation, Cache cache, Object key, RuntimeException exception) {
        log.warn(
            "Redis cache {} failed for cache='{}' key='{}' - falling back to source ({}: {})",
            operation,
            cache.getName(),
            key,
            exception.getClass().getSimpleName(),
            exception.getMessage()
        );
    }
}
