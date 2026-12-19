package com.shiyu.ai.common.storage.api;

import java.time.Duration;

/**
 * 管理 Distributed Lease 相关的运行时状态、注册信息或临时数据。
 */
public interface DistributedLeaseStore {

    /**
     * 尝试获取租约：key 无持有者或原租约已过期时以 owner 名义持有 ttl 时长，
     * 同一 owner 重复获取视为续租；已被他人持有且未过期时不抢占。
     *
     * @param key 租约键，标识被互斥保护的资源或任务
     * @param owner 持有者标识，续租与释放时须与获取时一致
     * @param ttl 租约有效期，超时未续租自动失效
     * @return 成功持有（或同 owner 续持）返回 true，被他人持有返回 false
     */
    boolean tryAcquire(String key, String owner, Duration ttl);

    /**
     * 续租：仅当 key 当前持有者仍是 owner 时把有效期延长为从现在起 ttl；
     * 租约不存在或已被他人接管时不做任何事。
     *
     * @param key 租约键，标识被互斥保护的资源或任务
     * @param owner 持有者标识，须与获取租约时一致
     * @param ttl 续租后的有效期，从调用时刻起算
     * @return 续租成功返回 true，租约不存在或持有者不匹配返回 false
     */
    boolean renew(String key, String owner, Duration ttl);

    /**
     * 释放租约：仅当 key 当前持有者是 owner 时删除租约，他人持有的租约不受影响；
     * 租约不存在时静默返回。
     *
     * @param key 租约键，标识被互斥保护的资源或任务
     * @param owner 持有者标识，须与获取租约时一致
     */
    void release(String key, String owner);

    /**
     * 执行 Distributed Lease 相关业务数据，并返回处理结果。
     *
     * @param key 用于定位或筛选目标业务对象的业务值。
     * @param ttl 用于完成本次业务处理的 ttl 参数。
     * @return 返回本次条件判断是否成立。
     */
    default boolean acquire(String key, Duration ttl) {
        return tryAcquire(key, owner(key), ttl);
    }

    /**
     * 执行 Distributed Lease 相关业务数据，并返回处理结果。
     *
     * @param key 用于定位或筛选目标业务对象的业务值。
     * @param ttl 用于完成本次业务处理的 ttl 参数。
     * @return 返回本次条件判断是否成立。
     */
    default boolean renew(String key, Duration ttl) {
        return renew(key, owner(key), ttl);
    }

    /**
     * 执行 Distributed Lease 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param key 用于定位或筛选目标业务对象的业务值。
     */
    default void release(String key) {
        release(key, owner(key));
    }

    /**
     * 执行 Distributed Lease 相关业务数据，并返回处理结果。
     *
     * @param key 用于定位或筛选目标业务对象的业务值。
     * @return 返回 Distributed Lease 相关操作生成的结果数据。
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
