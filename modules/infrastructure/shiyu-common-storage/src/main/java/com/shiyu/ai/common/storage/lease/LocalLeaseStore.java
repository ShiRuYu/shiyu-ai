package com.shiyu.ai.common.storage.lease;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import com.shiyu.ai.common.storage.config.ConditionalOnRedisProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内租约存储（Redis 未启用时）：ConcurrentHashMap 保存 owner 与 nanoTime 过期点，compute 原子判定；仅单实例互斥，重启即失效。
 */
@Component
@ConditionalOnRedisProvider("disabled")
public class LocalLeaseStore implements DistributedLeaseStore {
    private final ConcurrentHashMap<String, Lease> leases = new ConcurrentHashMap<>();

    /**
     * 原子获取租约：无记录或已过期时写入本 owner；同 owner 未过期重复获取视为续租、延长过期
     * （与接口语义及 Redis 实现一致）；他人未过期持有时保留原持有者。参数非法返回 false。
     *
     * @param key 租约键
     * @param owner 持有者标识
     *
     * @param ttl 有效期，须为正
     * @return 成功持有（或同 owner 续持）返回 true，被他人持有返回 false
     */
    public boolean tryAcquire(String key, String owner, Duration ttl) {
        if (invalid(key, owner, ttl)) {
            return false;
        }
        long now = System.nanoTime();
        boolean[] acquired = {false};
        leases.compute(
                key,
                (k, old) -> {
                    if (old == null || old.expiresAt <= now || old.owner.equals(owner)) {
                        acquired[0] = true;
                        return new Lease(owner, now + ttl.toNanos());
                    }
                    return old;
                });
        return acquired[0];
    }

    /**
     * 续租：记录存在、未过期且 owner 匹配时把过期点推后 ttl；已过期的租约视为不存在，
     * 拒绝续租并清除记录（与 Redis 中 key 过期即消失一致），须重新 tryAcquire。
     *
     * @param key 租约键
     * @param owner 持有者标识
     *
     * @param ttl 续租时长，须为正
     * @return 续租成功返回 true，租约不存在、已过期或持有者不匹配返回 false
     */
    public boolean renew(String key, String owner, Duration ttl) {
        if (invalid(key, owner, ttl)) {
            return false;
        }
        long now = System.nanoTime();
        boolean[] renewed = {false};
        leases.computeIfPresent(
                key,
                (k, old) -> {
                    if (old.expiresAt <= now) {
                        return null;
                    }
                    if (!old.owner.equals(owner)) {
                        return old;
                    }
                    renewed[0] = true;
                    return new Lease(owner, now + ttl.toNanos());
                });
        return renewed[0];
    }

    /**
     * 释放租约：仅 owner 匹配时删除记录；key/owner 为空时静默返回。
     *
     * @param key 租约键
     * @param owner 持有者标识
     */
    public void release(String key, String owner) {
        if (key == null || key.isBlank() || owner == null || owner.isBlank()) {
            return;
        }
        leases.computeIfPresent(key, (k, old) -> old.owner.equals(owner) ? null : old);
    }

    private boolean invalid(String key, String owner, Duration ttl) {
        return key == null
                || key.isBlank()
                || owner == null
                || owner.isBlank()
                || ttl == null
                || ttl.isZero()
                || ttl.isNegative();
    }

    /**
     * 一条租约：持有者与 nanoTime 过期点。
     */
    private record Lease(String owner, long expiresAt) {}
}
