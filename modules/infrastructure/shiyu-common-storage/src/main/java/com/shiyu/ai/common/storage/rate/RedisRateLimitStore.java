package com.shiyu.ai.common.storage.rate;

import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.config.RedisInfrastructureProperties;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

/**
 * Redis 固定窗口限流：key 为 {prefix}:rate:{key}，Lua 脚本先与上限比较、未超限才 incrby 累计并设窗口过期，跨实例共享计数。
 */
public final class RedisRateLimitStore implements RateLimitStore {

    private static final DefaultRedisScript<Long> CONSUME =
            new DefaultRedisScript<>(
                    """
                    local current = tonumber(redis.call('get', KEYS[1]) or '0')
                    if current + tonumber(ARGV[1]) > tonumber(ARGV[2]) then return 0 end
                    redis.call('incrby', KEYS[1], ARGV[1])
                    if redis.call('pttl', KEYS[1]) == -1 then
                      redis.call('pexpire', KEYS[1], ARGV[3])
                    end
                    return 1
                    """,
                    Long.class);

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
    public RedisRateLimitStore(
            StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /**
     * Lua 原子判定并累计 permits：超限不累计、也不开启新窗口，被拒请求不占用后续额度；
     * 无过期时间的存量 key 在首次放行时补设窗口过期。参数非法（key 空、permits/limit 非正、window 非正）直接返回 false。
     *
     * @param key 限流维度键
     * @param permits 本次消耗许可数
     *
     * @param limit 窗口上限
     * @param window 窗口时长（最少按 1ms）
     *
     * @return 累计不超过 limit 返回 true
     */
    @Override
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
        long windowMillis = Math.max(1L, window.toMillis());
        Long result =
                redis.execute(
                        CONSUME,
                        List.of(properties.key("rate", key)),
                        String.valueOf(permits),
                        String.valueOf(limit),
                        String.valueOf(windowMillis));
        return result != null && result == 1L;
    }
}
