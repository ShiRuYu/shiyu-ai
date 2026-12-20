package com.shiyu.ai.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.storage.rate.LocalRateLimitStore;

import org.junit.jupiter.api.Test;

import java.time.Duration;

/**
 * 验证本地限流超限不累计：被拒请求不占用后续额度，也不开启新窗口。
 */
class RateLimitStoreTest {

    @Test
    void rejectedConsumeDoesNotAccumulatePermits() {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofMinutes(1);

        assertThat(store.consume("tenant-1", 6, 10, window)).isTrue();
        assertThat(store.consume("tenant-1", 6, 10, window)).isFalse();
        // 若被拒的 6 已累计，此时已用 12，剩余额度 4 也会被拒。
        assertThat(store.consume("tenant-1", 4, 10, window)).isTrue();
        assertThat(store.consume("tenant-1", 1, 10, window)).isFalse();
    }

    @Test
    void firstRequestOverLimitDoesNotConsumeQuota() {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofMinutes(1);

        assertThat(store.consume("tenant-1", 11, 10, window)).isFalse();
        assertThat(store.consume("tenant-1", 10, 10, window)).isTrue();
    }

    @Test
    void invalidArgumentsAreRejectedWithoutAccumulating() {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofMinutes(1);

        assertThat(store.consume(null, 1, 10, window)).isFalse();
        assertThat(store.consume(" ", 1, 10, window)).isFalse();
        assertThat(store.consume("tenant-1", 0, 10, window)).isFalse();
        assertThat(store.consume("tenant-1", -5, 10, window)).isFalse();
        assertThat(store.consume("tenant-1", 1, 0, window)).isFalse();
        assertThat(store.consume("tenant-1", 1, 10, null)).isFalse();
        assertThat(store.consume("tenant-1", 1, 10, Duration.ZERO)).isFalse();
        assertThat(store.consume("tenant-1", 10, 10, window)).isTrue();
    }

    @Test
    void windowExpiryResetsCount() throws Exception {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofMillis(100);

        assertThat(store.consume("tenant-1", 10, 10, window)).isTrue();
        assertThat(store.consume("tenant-1", 1, 10, window)).isFalse();

        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        boolean reset = false;
        while (System.nanoTime() < deadline) {
            if (store.consume("tenant-1", 10, 10, window)) {
                reset = true;
                break;
            }
            Thread.sleep(10);
        }
        assertThat(reset).isTrue();
    }
}
