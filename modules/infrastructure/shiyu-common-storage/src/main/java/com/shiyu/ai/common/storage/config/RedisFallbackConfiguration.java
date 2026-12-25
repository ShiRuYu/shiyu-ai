package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.idempotency.LocalIdempotencyStore;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Redis 未启用（provider=disabled）时的回退自动装配：幂等存储改用进程内本地实现，仅单实例有效。
 * 经 AutoConfiguration.imports 登记，与 {@link RedisInfrastructureConfiguration} 按 provider 二选一；
 * 组合根全包扫描与 imports 双路到达时同类只解析一次（见该类说明）。
 */
@AutoConfiguration
@ConditionalOnRedisProvider("disabled")
public class RedisFallbackConfiguration {

    /**
     * 注册本地幂等存储 Bean；使用方已有 IdempotencyStore 时退让。
     *
     * @return 进程内幂等键存储
     */
    @Bean
    @ConditionalOnMissingBean(IdempotencyStore.class)
    public IdempotencyStore localIdempotencyStore() {
        return new LocalIdempotencyStore();
    }
}
