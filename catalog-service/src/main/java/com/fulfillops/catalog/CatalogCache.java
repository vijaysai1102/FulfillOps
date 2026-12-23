package com.fulfillops.catalog;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Cache-aside storage for catalog reads.
 *
 * <p>Every key contains a generation number. A write bumps the generation, which makes all older entries unreachable
 * at once; the TTL then removes them. A reader that loaded old data before the write stores it under the old
 * generation, so it cannot overwrite fresh data. Redis failures fall back to the database.
 */
@Component
public class CatalogCache {

    private static final Logger log = LoggerFactory.getLogger(CatalogCache.class);
    private static final String GENERATION_KEY = "catalog:generation";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;
    private final CacheProperties properties;

    public CatalogCache(StringRedisTemplate redis, ObjectMapper objectMapper, MeterRegistry meterRegistry,
                        CacheProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.properties = properties;
    }

    public <T> T getOrLoad(String key, TypeReference<T> type, Supplier<T> loader) {
        if (!properties.enabled()) {
            return loader.get();
        }
        String versionedKey;
        try {
            versionedKey = "catalog:" + currentGeneration() + ":" + key;
            String cached = redis.opsForValue().get(versionedKey);
            if (cached != null) {
                count("hit");
                return objectMapper.readValue(cached, type);
            }
        } catch (DataAccessException | JsonProcessingException exception) {
            count("error");
            log.warn("Catalog cache read failed; using the database: {}", exception.getMessage());
            return loader.get();
        }
        count("miss");
        T loaded = loader.get();
        store(versionedKey, loaded);
        return loaded;
    }

    /** Invalidates after commit; doing it earlier would let a reader cache the old row again. */
    public void invalidateAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redis.opsForValue().increment(GENERATION_KEY);
                } catch (DataAccessException exception) {
                    log.error("Catalog cache invalidation failed; entries may be stale for up to {}",
                            properties.ttl(), exception);
                }
            }
        });
    }

    private String currentGeneration() {
        String generation = redis.opsForValue().get(GENERATION_KEY);
        return generation == null ? "0" : generation;
    }

    private void store(String key, Object value) {
        try {
            redis.opsForValue().set(key, objectMapper.writeValueAsString(value), properties.ttl());
        } catch (DataAccessException | JsonProcessingException exception) {
            log.warn("Catalog cache write failed: {}", exception.getMessage());
        }
    }

    private void count(String outcome) {
        meterRegistry.counter("fulfillops.catalog.cache", "outcome", outcome).increment();
    }

    @ConfigurationProperties("fulfillops.cache")
    public record CacheProperties(boolean enabled, Duration ttl) {
    }
}
