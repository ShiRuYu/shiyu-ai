package com.shiyu.ai.common.foundation.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.benmanes.caffeine.cache.Cache;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** 验证 CacheFactory 统一开启统计、按名登记、指标钩子推送且钩子异常被隔离。 */
class CacheFactoryTest {

    @AfterEach
    void clearHook() {
        CacheFactory.setMetricsHook(null);
    }

    @Test
    void newCacheAppliesCustomizerAndRecordsStats() {
        Cache<String, String> cache =
                CacheFactory.newCache(
                        "test.factory.basic",
                        builder -> builder.maximumSize(10).expireAfterWrite(Duration.ofMinutes(1)));
        cache.put("k", "v");
        assertThat(cache.getIfPresent("k")).isEqualTo("v");
        assertThat(cache.getIfPresent("missing")).isNull();
        assertThat(cache.stats().hitCount()).isEqualTo(1);
        assertThat(cache.stats().missCount()).isEqualTo(1);
        assertThat(CacheFactory.statsSnapshot()).containsKey("test.factory.basic");
    }

    @Test
    void publishStatsInvokesHookPerCacheAndIsolatesHookFailure() {
        CacheFactory.newCache("test.factory.hook", builder -> builder.maximumSize(10));
        Map<String, Long> seen = new ConcurrentHashMap<>();
        AtomicInteger calls = new AtomicInteger();
        CacheFactory.setMetricsHook(
                (name, stats) -> {
                    calls.incrementAndGet();
                    if (name.equals("test.factory.hook")) {
                        throw new IllegalStateException("hook boom");
                    }
                    seen.put(name, stats.requestCount());
                });
        CacheFactory.publishStats();
        assertThat(calls.get()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void publishStatsWithoutHookIsNoop() {
        CacheFactory.setMetricsHook(null);
        CacheFactory.publishStats();
    }
}
