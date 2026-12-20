package com.shiyu.ai.common.storage.api;

import java.time.Duration;

/**
 * 幂等键存储：以带 TTL 的键标记某次操作已处理，防重复提交/重复消费；过期后同一键可再次占用。
 */
public interface IdempotencyStore {

    /**
     * 原子地占用幂等键：键不存在（或已过期）时写入并设过期时间。
     *
     * @param key 幂等键，唯一标识一次操作
     *
     * @param ttl 占用有效期，期内重复调用视为重复操作
     * @return 本次成功占用返回 true，键已存在返回 false
     */
    boolean putIfAbsent(String key, Duration ttl);

    /**
     * 判断幂等键是否仍在有效期内（不占用、不续期）。
     *
     * @param key 幂等键
     *
     * @return 键存在且未过期返回 true
     */
    boolean contains(String key);
}
