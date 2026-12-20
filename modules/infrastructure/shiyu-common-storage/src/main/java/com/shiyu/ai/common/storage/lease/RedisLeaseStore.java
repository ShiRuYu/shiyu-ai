package com.shiyu.ai.common.storage.lease;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.config.RedisInfrastructureProperties;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;

/**
 * Redis 分布式租约：key 为 {prefix}:lease:{key}、值为 owner、带毫秒过期；获取/续租/释放均用 Lua 脚本保证判定与写入原子。key 或 owner 为空直接失败。
 */
public final class RedisLeaseStore implements DistributedLeaseStore {

    private static final DefaultRedisScript<Long> ACQUIRE =
            new DefaultRedisScript<>(
                    """
                    if redis.call('exists', KEYS[1]) == 0 then
                      redis.call('psetex', KEYS[1], ARGV[2], ARGV[1])
                      return 1
                    end
                    if redis.call('get', KEYS[1]) == ARGV[1] then
                      redis.call('pexpire', KEYS[1], ARGV[2])
                      return 1
                    end
                    return 0
                    """,
                    Long.class);

    private static final DefaultRedisScript<Long> RENEW =
            new DefaultRedisScript<>(
                    """
                    if redis.call('get', KEYS[1]) == ARGV[1] then
                      redis.call('pexpire', KEYS[1], ARGV[2])
                      return 1
                    end
                    return 0
                    """,
                    Long.class);

    private static final DefaultRedisScript<Long> RELEASE =
            new DefaultRedisScript<>(
                    """
                    if redis.call('get', KEYS[1]) == ARGV[1] then
                      return redis.call('del', KEYS[1])
                    end
                    return 0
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
    public RedisLeaseStore(StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    /**
     * Lua 原子获取：key 不存在则 psetex 写入；已是本 owner 则 pexpire 续期；他人持有不抢占。
     *
     * @param key 租约键
     * @param owner 持有者标识
     *
     * @param ttl 有效期（最少按 1ms）
     * @return 成功持有/续持返回 true
     */
    @Override
    public boolean tryAcquire(String key, String owner, Duration ttl) {
        if (ttl == null || ttl.isZero() || ttl.isNegative()) return false;
        return execute(ACQUIRE, key, owner, ttl) == 1L;
    }

    /**
     * Lua 原子续租：仅当前值等于 owner 时 pexpire 延长。
     *
     * @param key 租约键
     * @param owner 持有者标识
     *
     * @param ttl 续租时长
     * @return 续租成功返回 true
     */
    @Override
    public boolean renew(String key, String owner, Duration ttl) {
        // key 已过期时 Redis 中不存在，脚本 get 不等于 owner，续租自然拒绝，不会复活过期租约。
        if (ttl == null || ttl.isZero() || ttl.isNegative()) return false;
        return execute(RENEW, key, owner, ttl) == 1L;
    }

    /**
     * Lua 原子释放：仅当前值等于 owner 时删除 key。
     *
     * @param key 租约键
     * @param owner 持有者标识
     */
    @Override
    public void release(String key, String owner) {
        execute(RELEASE, key, owner, Duration.ZERO);
    }

    private long execute(DefaultRedisScript<Long> script, String key, String owner, Duration ttl) {
        if (key == null || key.isBlank() || owner == null || owner.isBlank()) return 0L;
        long millis = Math.max(1L, ttl.toMillis());
        Long result =
                redis.execute(
                        script,
                        List.of(properties.key("lease", key)),
                        owner,
                        String.valueOf(millis));
        return result == null ? 0L : result;
    }
}
