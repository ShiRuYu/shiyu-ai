package com.shiyu.ai.common.storage.idempotency;

import com.shiyu.ai.common.storage.api.IdempotencyStore;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内幂等键存储：ConcurrentHashMap 保存 nanoTime 过期点，过期键在访问时惰性清理；仅单实例防重。
 */
public final class LocalIdempotencyStore implements IdempotencyStore {

    private final ConcurrentHashMap<String, Long> keys = new ConcurrentHashMap<>();

    /**
     * 原子占用幂等键：无记录或已过期才写入新过期点。key 空或 ttl 非正直接返回 false。
     *
     * @param key 幂等键
     * @param ttl 占用有效期
     *
     * @return 本次占用成功返回 true
     */
    @Override
    public boolean putIfAbsent(String key, Duration ttl) {
        if (key == null || key.isBlank() || ttl == null || ttl.isNegative() || ttl.isZero())
            return false;
        long expiresAt = System.nanoTime() + ttl.toNanos();
        return keys.compute(
                        key,
                        (ignored, current) ->
                                current == null || current <= System.nanoTime()
                                        ? expiresAt
                                        : current)
                == expiresAt;
    }

    /**
     * 判断键是否未过期；已过期则顺手移除并返回 false。
     *
     * @param key 幂等键
     * @return 存在且未过期返回 true
     */
    @Override
    public boolean contains(String key) {
        if (key == null || key.isBlank()) return false;
        Long expiresAt = keys.get(key);
        if (expiresAt == null) return false;
        if (expiresAt <= System.nanoTime()) {
            keys.remove(key, expiresAt);
            return false;
        }
        return true;
    }
}
