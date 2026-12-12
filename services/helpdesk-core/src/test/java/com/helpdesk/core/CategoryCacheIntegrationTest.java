package com.helpdesk.core;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.helpdesk.core.config.CacheConfig;
import com.helpdesk.core.dto.CategoryDtos.CategoryRequest;
import com.helpdesk.core.repository.CategoryRepository;
import com.helpdesk.core.service.CategoryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("test")
class CategoryCacheIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
        .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("app.cache.enabled", () -> "true");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("spring.data.redis.password", () -> "");
    }

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private CacheManager cacheManager;

    @MockitoSpyBean
    private CategoryRepository categoryRepository;

    @Test
    void cacheAsideHitsRedisAndInvalidatesOnWrite() {
        Cache cache = cacheManager.getCache(CacheConfig.CATEGORIES_CACHE);
        assertNotNull(cache, "categories cache must be configured");
        cache.clear();
        clearInvocations(categoryRepository);

        categoryService.listCategories(true);
        assertNotNull(cache.get(true), "first read should populate Redis (MISS -> PUT)");
        categoryService.listCategories(true);
        verify(categoryRepository, times(1)).findByActiveTrueOrderByCodeAsc();

        categoryService.createCategory(
            new CategoryRequest("CACHE_T7", "Cache Test Phase 7", "Cache-aside verification", true)
        );
        assertNull(cache.get(true), "write must invalidate cached category lists");

        categoryService.listCategories(true);
        verify(categoryRepository, times(2)).findByActiveTrueOrderByCodeAsc();
    }
}
