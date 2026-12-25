package com.shiyu.ai.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.storage.rate.LocalRateLimitStore;

import org.junit.jupiter.api.Test;

import java.time.Duration;

/**
 * 验证本地限流：固定窗超限不累计（被拒不占额度、不开新窗）；滑动窗尝试即计数、
 * 超限封禁、封禁期不计数、reset 清除，语义与原 LoginRateLimiter 一致。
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

    @Test
    void slidingWindowAllowsUpToLimitThenLocks() {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofSeconds(60);
        Duration lock = Duration.ofSeconds(60);
        for (int i = 0; i < 5; i++) {
            assertThat(store.consumeSlidingWindow("10.0.0.1", 5, window, lock).allowed())
                    .isTrue();
        }
        var sixth = store.consumeSlidingWindow("10.0.0.1", 5, window, lock);
        assertThat(sixth.allowed()).isFalse();
        assertThat(sixth.locked()).isTrue();
        assertThat(sixth.lockRemainingMillis()).isBetween(1L, lock.toMillis());
        // 封禁期拒绝且不计数、不延长；其他 key 不受影响。
        var duringLock = store.consumeSlidingWindow("10.0.0.1", 5, window, lock);
        assertThat(duringLock.allowed()).isFalse();
        assertThat(duringLock.lockRemainingMillis())
                .isLessThanOrEqualTo(sixth.lockRemainingMillis());
        assertThat(store.consumeSlidingWindow("10.0.0.2", 5, window, lock).allowed()).isTrue();
        // reset 清除尝试与封禁。
        store.reset("10.0.0.1");
        assertThat(store.consumeSlidingWindow("10.0.0.1", 5, window, lock).allowed()).isTrue();
    }

    @Test
    void slidingWindowSlidesAndLockExpires() throws Exception {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofMillis(120);
        Duration lock = Duration.ofMillis(120);
        assertThat(store.consumeSlidingWindow("k", 1, window, lock).allowed()).isTrue();
        assertThat(store.consumeSlidingWindow("k", 1, window, lock).locked()).isTrue();
        long deadline = System.nanoTime() + Duration.ofSeconds(3).toNanos();
        boolean allowedAgain = false;
        while (System.nanoTime() < deadline) {
            if (store.consumeSlidingWindow("k", 1, window, lock).allowed()) {
                allowedAgain = true;
                break;
            }
            Thread.sleep(10);
        }
        assertThat(allowedAgain).isTrue();
    }

    @Test
    void slidingWindowInvalidArgumentsRejectedWithoutCounting() {
        LocalRateLimitStore store = new LocalRateLimitStore();
        Duration window = Duration.ofSeconds(60);
        assertThat(store.consumeSlidingWindow(null, 5, window, window).allowed()).isFalse();
        assertThat(store.consumeSlidingWindow("k", 0, window, window).locked()).isFalse();
        assertThat(store.consumeSlidingWindow("k", 5, null, window).allowed()).isFalse();
        assertThat(store.consumeSlidingWindow("k", 5, window, Duration.ZERO).allowed()).isFalse();
        assertThat(store.consumeSlidingWindow("k", 5, window, window).allowed()).isTrue();
        store.reset(null);
        store.reset(" ");
    }
}
