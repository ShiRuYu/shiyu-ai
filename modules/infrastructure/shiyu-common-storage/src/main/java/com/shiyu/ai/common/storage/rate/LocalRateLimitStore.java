package com.shiyu.ai.common.storage.rate;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.security.*;

import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内限流（Redis 未启用时，由 RedisFallbackConfiguration 装配）：固定窗每 key
 * 一条窗口记录（过期点+已用许可）compute 原子累计；滑动窗每 key 一条尝试时间戳
 * 队列加封禁截止时刻，读写在条目上同步。仅单实例计数；过期条目由
 * {@link #cleanupExpired()} 周期清理（@Scheduled 依赖 foundation AsyncConfig
 * 的 @EnableScheduling，直接 new 的测试实例不清理也不影响判定）。
 */
public class LocalRateLimitStore implements RateLimitStore {
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, SlidingEntry> sliding = new ConcurrentHashMap<>();

    /**
     * 先判定后累计：当前窗口已用加 permits 不超过 limit 才计入（无窗口或已过期则开新窗）；
     * 超限不累计、也不开启新窗口，被拒请求不占用后续额度。参数非法直接返回 false，与 Redis 实现一致。
     *
     * @param key 限流维度键
     * @param permits 本次消耗许可数
     *
     * @param limit 窗口上限
     * @param window 窗口时长
     *
     * @return 累计不超过 limit 返回 true
     */
    public boolean consume(String key, long permits, long limit, Duration window) {
        if (key == null
                || key.isBlank()
                || permits <= 0
                || limit <= 0
                || window == null
                || window.isZero()
                || window.isNegative()) {
            return false;
        }
        long now = System.nanoTime();
        boolean[] accepted = {false};
        windows.compute(
                key,
                (k, old) -> {
                    boolean live = old != null && old.expiresAt > now;
                    long used = live ? old.used : 0L;
                    // 用减法比较避免 used + permits 溢出（limit 调小后 used 大于 limit 也能正确拒绝）。
                    if (permits > limit - used) {
                        return live ? old : null;
                    }
                    accepted[0] = true;
                    return new Window(
                            live ? old.expiresAt : now + window.toNanos(), used + permits);
                });
        return accepted[0];
    }

    /**
     * 滑动窗计数：封禁期内拒绝且不计数；否则剔除窗口外尝试、计入本次，
     * 累计超过 limit 时按 lockDuration 封禁并拒绝本次。参数非法拒绝且不计数，
     * 与 Redis 实现一致。
     *
     * @param key 限流维度键
     * @param limit 窗口内最大尝试次数
     * @param window 滑动窗口时长
     * @param lockDuration 超限封禁时长
     * @return 放行/封禁/非法拒绝判定
     */
    @Override
    public Decision consumeSlidingWindow(
            String key, long limit, Duration window, Duration lockDuration) {
        if (key == null
                || key.isBlank()
                || limit <= 0
                || window == null
                || window.isZero()
                || window.isNegative()
                || lockDuration == null
                || lockDuration.isZero()
                || lockDuration.isNegative()) {
            return Decision.rejectedDecision();
        }
        long now = System.currentTimeMillis();
        SlidingEntry entry = sliding.computeIfAbsent(key, k -> new SlidingEntry());
        synchronized (entry) {
            if (entry.lockedUntil > now) {
                return Decision.lockedDecision(entry.lockedUntil - now);
            }
            long cutoff = now - window.toMillis();
            while (!entry.attempts.isEmpty() && entry.attempts.peekFirst() < cutoff) {
                entry.attempts.pollFirst();
            }
            entry.attempts.addLast(now);
            if (entry.attempts.size() > limit) {
                entry.lockedUntil = now + lockDuration.toMillis();
                return Decision.lockedDecision(lockDuration.toMillis());
            }
            return Decision.allowedDecision();
        }
    }

    /**
     * 清除滑动窗尝试与封禁；key 空为空操作。
     *
     * @param key 限流维度键
     */
    @Override
    public void reset(String key) {
        if (key != null && !key.isBlank()) {
            sliding.remove(key);
        }
    }

    /**
     * 周期清理过期条目防 map 无限增长：固定窗过期即删；滑动窗封禁已过期整条删
     * （与原 LoginRateLimiter 清理语义一致），否则剔除窗口外尝试、空且未封禁则删。
     * 滑动窗清理按最长窗口假设 1 小时剔除——实际窗口由调用方传入且远小于此，
     * 这里只回收明显陈旧的尝试，不影响任何在窗判定。
     */
    @Scheduled(initialDelayString = "PT5M", fixedDelayString = "PT5M")
    public void cleanupExpired() {
        long nanoNow = System.nanoTime();
        windows.values().removeIf(window -> window.expiresAt <= nanoNow);
        long now = System.currentTimeMillis();
        long staleCutoff = now - Duration.ofHours(1).toMillis();
        sliding.values()
                .removeIf(
                        entry -> {
                            synchronized (entry) {
                                if (entry.lockedUntil > 0 && entry.lockedUntil < now) {
                                    return true;
                                }
                                entry.attempts.removeIf(t -> t < staleCutoff);
                                return entry.attempts.isEmpty() && entry.lockedUntil < now;
                            }
                        });
    }

    /**
     * 一个计数窗口：nanoTime 过期点与窗口内已用许可数。
     */
    private record Window(long expiresAt, long used) {}

    /**
     * 单个 key 的滑动窗状态：尝试时间戳（epoch 毫秒）队列与封禁截止时刻，
     * 读写均在该对象上同步，保证计数与封禁判定原子。
     */
    private static final class SlidingEntry {
        private final Deque<Long> attempts = new ArrayDeque<>();
        private long lockedUntil;
    }
}
