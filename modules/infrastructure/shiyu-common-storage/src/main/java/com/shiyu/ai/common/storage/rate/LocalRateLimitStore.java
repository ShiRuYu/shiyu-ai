package com.shiyu.ai.common.storage.rate;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.security.*;

import com.shiyu.ai.common.storage.config.ConditionalOnRedisProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内固定窗口限流（Redis 未启用时）：每 key 一条窗口记录（过期点+已用许可），compute 原子累计；仅单实例计数。
 */
@Component
@ConditionalOnRedisProvider("disabled")
public class LocalRateLimitStore implements RateLimitStore {
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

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
     * 一个计数窗口：nanoTime 过期点与窗口内已用许可数。
     */
    private record Window(long expiresAt, long used) {}
}
