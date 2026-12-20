package com.shiyu.ai.common.storage.api;

import java.time.Duration;

/**
 * 分布式租约存储：以带过期时间的持有者标记实现跨实例互斥，同一 key 同一时刻至多一个 owner；无显式 owner 的默认方法以当前实例+线程作为持有者。
 */
public interface DistributedLeaseStore {

    /**
     * 尝试获取租约：key 无持有者或原租约已过期时以 owner 名义持有 ttl 时长，
     * 同一 owner 重复获取视为续租；已被他人持有且未过期时不抢占。
     *
     * @param key 租约键，标识被互斥保护的资源或任务
     *
     * @param owner 持有者标识，续租与释放时须与获取时一致
     * @param ttl 租约有效期，超时未续租自动失效
     *
     * @return 成功持有（或同 owner 续持）返回 true，被他人持有返回 false；
     *     key/owner 为空或 ttl 非正同样返回 false
     */
    boolean tryAcquire(String key, String owner, Duration ttl);

    /**
     * 续租：仅当 key 当前持有者仍是 owner 且租约未过期时把有效期延长为从现在起 ttl；
     * 租约不存在、已过期或已被他人接管时不做任何事（过期后须重新 tryAcquire，不能靠续租复活）。
     *
     * @param key 租约键，标识被互斥保护的资源或任务
     *
     * @param owner 持有者标识，须与获取租约时一致
     * @param ttl 续租后的有效期，从调用时刻起算
     *
     * @return 续租成功返回 true，租约不存在、已过期或持有者不匹配返回 false；
     *     key/owner 为空或 ttl 非正同样返回 false
     */
    boolean renew(String key, String owner, Duration ttl);

    /**
     * 释放租约：仅当 key 当前持有者是 owner 时删除租约，他人持有的租约不受影响；
     * 租约不存在时静默返回。
     *
     * @param key 租约键，标识被互斥保护的资源或任务
     *
     * @param owner 持有者标识，须与获取租约时一致
     */
    void release(String key, String owner);

    /**
     * 以当前实例+线程为 owner 尝试获取租约，语义同 {@link #tryAcquire}。
     * 注意同一线程后续须用无 owner 的 renew/release 才能匹配。
     *
     * @param key 租约键
     *
     * @param ttl 租约有效期
     * @return 成功持有返回 true，被他人持有返回 false
     */
    default boolean acquire(String key, Duration ttl) {
        return tryAcquire(key, owner(key), ttl);
    }

    /**
     * 以当前实例+线程为 owner 续租，语义同 {@link #renew(String, String, Duration)}。
     *
     * @param key 租约键
     *
     * @param ttl 续租后的有效期，从调用时刻起算
     * @return 续租成功返回 true，租约不存在或持有者不匹配返回 false
     */
    default boolean renew(String key, Duration ttl) {
        return renew(key, owner(key), ttl);
    }

    /**
     * 以当前实例+线程为 owner 释放租约，语义同 {@link #release(String, String)}。
     *
     * @param key 租约键
     */
    default void release(String key) {
        release(key, owner(key));
    }

    /**
     * 拼无显式 owner 时的持有者标识：实现类名+实例 identityHashCode+线程 id+key，
     * 使同一实例同一线程对同一 key 的 acquire/renew/release 能互相匹配。
     *
     * @param key 租约键
     *
     * @return 持有者标识字符串
     */
    private String owner(String key) {
        return getClass().getName()
                + "@"
                + System.identityHashCode(this)
                + ":thread-"
                + Thread.currentThread().threadId()
                + ":"
                + key;
    }
}
