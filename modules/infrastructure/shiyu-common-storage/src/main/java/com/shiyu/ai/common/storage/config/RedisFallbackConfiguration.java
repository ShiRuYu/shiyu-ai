package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.idempotency.LocalIdempotencyStore;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redis 未启用（provider=disabled）时的回退装配：幂等存储改用进程内本地实现，仅单实例有效。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnRedisProvider("disabled")
public class RedisFallbackConfiguration {

    /**
     * 注册本地幂等存储 Bean。
     *
     * @return 进程内幂等键存储
     */
    @Bean
    public IdempotencyStore localIdempotencyStore() {
        return new LocalIdempotencyStore();
    }
}
