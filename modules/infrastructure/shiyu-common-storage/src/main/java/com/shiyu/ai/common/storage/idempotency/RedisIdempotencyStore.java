package com.shiyu.ai.common.storage.idempotency;

import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.config.RedisInfrastructureProperties;

import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * Redis 幂等键存储：key 为 {prefix}:idempotency:{key}，SET NX 带 TTL 原子占用，跨实例防重。
 */
public final class RedisIdempotencyStore implements IdempotencyStore {

    /**
     * 字符串 Redis 模板。
     */
    private final StringRedisTemplate redis;
    /**
     * Redis 配置，提供 key 前缀。
     */
    private final RedisInfrastructureProperties properties;

    /**
     * 注入 Redis 模板与配置。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     */
    public RedisIdempotencyStore(
            StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /**
     * SET NX 占用幂等键并设 TTL；key 空或 ttl 非正直接返回 false。
     *
     * @param key 幂等键
     * @param ttl 占用有效期
     *
     * @return 本次占用成功返回 true，已存在返回 false
     */
    @Override
    public boolean putIfAbsent(String key, Duration ttl) {
        if (key == null || key.isBlank() || ttl == null || ttl.isNegative() || ttl.isZero())
            return false;
        return Boolean.TRUE.equals(
                redis.opsForValue().setIfAbsent(properties.key("idempotency", key), "1", ttl));
    }

    /**
     * 判断幂等键是否存在（Redis 自动过期）。
     *
     * @param key 幂等键
     * @return 存在返回 true，key 空返回 false
     */
    @Override
    public boolean contains(String key) {
        return key != null
                && !key.isBlank()
                && Boolean.TRUE.equals(redis.hasKey(properties.key("idempotency", key)));
    }
}
