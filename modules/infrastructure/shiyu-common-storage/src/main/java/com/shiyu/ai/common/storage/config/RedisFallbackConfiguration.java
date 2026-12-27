package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.idempotency.LocalIdempotencyStore;
import com.shiyu.ai.common.storage.lease.LocalLeaseStore;
import com.shiyu.ai.common.storage.rate.LocalRateLimitStore;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Redis 未启用（provider=disabled）时的回退自动装配：租约、幂等与限流存储改用进程内本地实现，仅单实例有效。
 * 三个本地实现都不靠 @Component 扫描装配（使用方只依赖接口、未必扫描 storage 包），
 * 在此显式注册，保证任何装配路径下 disabled 模式都有且仅有一个
 * DistributedLeaseStore / IdempotencyStore / RateLimitStore，不再出现租约 Store 无 Bean 的漏装配。
 * 经 AutoConfiguration.imports 登记，与 shiyu-common-storage-redis 模块的
 * RedisInfrastructureConfiguration 按 provider 二选一（未引入该模块时仅本回退生效）；
 * 组合根全包扫描与 imports 双路到达时同类只解析一次（见该类说明）。
 */
@AutoConfiguration
@ConditionalOnRedisProvider("disabled")
public class RedisFallbackConfiguration {

    /**
     * 注册本地租约存储 Bean；使用方已有 DistributedLeaseStore 时退让。
     *
     * @return 进程内租约存储
     */
    @Bean
    @ConditionalOnMissingBean(DistributedLeaseStore.class)
    public DistributedLeaseStore localLeaseStore() {
        return new LocalLeaseStore();
    }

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

    /**
     * 注册本地限流存储 Bean；使用方已有 RateLimitStore 时退让。
     *
     * @return 进程内限流计数存储
     */
    @Bean
    @ConditionalOnMissingBean(RateLimitStore.class)
    public RateLimitStore localRateLimitStore() {
        return new LocalRateLimitStore();
    }
}
