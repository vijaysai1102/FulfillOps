package com.fulfillops.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.catalog.CatalogCache.CacheProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class CatalogCacheTest {

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    @Test
    @SuppressWarnings("unchecked")
    void fallsBackToDatabaseWhenRedisIsUnavailable() {
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.get(anyString())).thenThrow(new RedisConnectionFailureException("down"));

        assertThat(cache(true).getOrLoad("key", new TypeReference<String>() { }, () -> "database"))
                .isEqualTo("database");
        assertThat(meterRegistry.counter("fulfillops.catalog.cache", "outcome", "error").count()).isEqualTo(1);
    }

    @Test
    void bypassesRedisWhenDisabled() {
        assertThat(cache(false).getOrLoad("key", new TypeReference<String>() { }, () -> "database"))
                .isEqualTo("database");
        verifyNoInteractions(redis);
    }

    private CatalogCache cache(boolean enabled) {
        return new CatalogCache(redis, new ObjectMapper(), meterRegistry,
                new CacheProperties(enabled, Duration.ofMinutes(1)));
    }
}
