package com.shiyu.ai.common.storage.rate;

import com.shiyu.ai.common.foundation.utils.Ids;
import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.config.RedisInfrastructureProperties;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

/**
 * Redis 限流：固定窗 key 为 {prefix}:rate:{key}，Lua 先与上限比较、未超限才
 * incrby 累计并设窗口过期；滑动窗用 {prefix}:rate:sliding:{key} 有序集合存
 * 尝试时刻、{prefix}:rate:lock:{key} 存封禁，单 Lua 脚本原子完成查封禁、
 * 剔窗口外、计入本次与超限封禁。跨实例共享计数。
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
     * 滑动窗脚本：KEYS[1]=尝试有序集合、KEYS[2]=封禁键；
     * ARGV[1]=窗口外截止（不含）、ARGV[2]=本次时刻、ARGV[3]=唯一成员、
     * ARGV[4]=集合过期毫秒（窗口+封禁，保证封禁后在窗尝试仍可计数）、
     * ARGV[5]=上限、ARGV[6]=封禁毫秒。返回 {1,0}=放行、{0,剩余毫秒}=封禁拒绝。
     */
    private static final DefaultRedisScript<java.util.List> CONSUME_SLIDING =
            new DefaultRedisScript<>(
                    """
                    local lockTtl = redis.call('pttl', KEYS[2])
                    if lockTtl > 0 then return {0, lockTtl} end
                    redis.call('zremrangebyscore', KEYS[1], '-inf', '(' .. ARGV[1])
                    redis.call('zadd', KEYS[1], ARGV[2], ARGV[3])
                    local count = redis.call('zcard', KEYS[1])
                    redis.call('pexpire', KEYS[1], ARGV[4])
                    if count > tonumber(ARGV[5]) then
                      redis.call('set', KEYS[2], '1', 'PX', ARGV[6])
                      return {0, tonumber(ARGV[6])}
                    end
                    return {1, 0}
                    """,
                    java.util.List.class);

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

    /**
     * Lua 原子滑动窗：封禁期内拒绝不计数；否则剔除窗口外尝试、计入本次，
     * 累计超过 limit 时设封禁键并拒绝本次。参数非法直接拒绝，与本地实现一致。
     *
     * @param key 限流维度键
     * @param limit 窗口内最大尝试次数
     * @param window 滑动窗口时长（最少按 1ms）
     * @param lockDuration 超限封禁时长（最少按 1ms）
     * @return 放行/封禁/非法拒绝判定
     */
    @Override
    @SuppressWarnings("unchecked")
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
        long windowMillis = Math.max(1L, window.toMillis());
        long lockMillis = Math.max(1L, lockDuration.toMillis());
        long now = System.currentTimeMillis();
        java.util.List<Object> result =
                redis.execute(
                        CONSUME_SLIDING,
                        List.of(
                                properties.key("rate", "sliding", key),
                                properties.key("rate", "lock", key)),
                        String.valueOf(now - windowMillis),
                        String.valueOf(now),
                        now + ":" + Ids.compact(),
                        String.valueOf(windowMillis + lockMillis),
                        String.valueOf(limit),
                        String.valueOf(lockMillis));
        if (result == null || result.size() < 2) {
            return Decision.rejectedDecision();
        }
        long allowed = ((Number) result.get(0)).longValue();
        long lockRemaining = ((Number) result.get(1)).longValue();
        return allowed == 1L
                ? Decision.allowedDecision()
                : Decision.lockedDecision(lockRemaining);
    }

    /**
     * 删除滑动窗尝试集合与封禁键；key 空为空操作。
     *
     * @param key 限流维度键
     */
    @Override
    public void reset(String key) {
        if (key != null && !key.isBlank()) {
            redis.delete(
                    List.of(
                            properties.key("rate", "sliding", key),
                            properties.key("rate", "lock", key)));
        }
    }
}
