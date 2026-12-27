package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.lease.LocalLeaseStore;
import com.shiyu.ai.common.storage.rate.LocalRateLimitStore;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 验证 Redis provider 切换：校验与装配必须用同一个归一化值。
 * provider=Redis（大写）以前能通过 validate()（归一化后是 redis），
 * 但 @ConditionalOnProperty 按原始值匹配不到 "redis"，本地回退也匹配不到
 * "disabled"，最终三种 store 全部零 Bean。
 */
@Tag("dev")
class RedisProviderSwitchTest {

    // LocalLeaseStore 不再靠扫描/手动注册：disabled 时由 RedisFallbackConfiguration 显式装配，
    // 本测试只给两个自动配置类，验证租约 Store 在任何 provider 下都不漏装配。
    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            RedisInfrastructureConfiguration.class,
                            RedisFallbackConfiguration.class);

    @Test
    void enablesRedisStoresForLowercaseProvider() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.redis.provider=redis")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(LettuceConnectionFactory.class);
                            assertThat(context).hasSingleBean(StringRedisTemplate.class);
                            assertThat(context).hasSingleBean(DistributedLeaseStore.class);
                            assertThat(context).hasSingleBean(RateLimitStore.class);
                            assertThat(context).hasSingleBean(IdempotencyStore.class);
                            assertThat(context).doesNotHaveBean(LocalLeaseStore.class);
                            assertThat(context).doesNotHaveBean(LocalRateLimitStore.class);
                        });
    }

    @Test
    void enablesRedisStoresForCapitalizedProvider() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.redis.provider=Redis")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(LettuceConnectionFactory.class);
                            assertThat(context).hasSingleBean(StringRedisTemplate.class);
                            assertThat(context).hasSingleBean(DistributedLeaseStore.class);
                            assertThat(context).hasSingleBean(RateLimitStore.class);
                            assertThat(context).hasSingleBean(IdempotencyStore.class);
                            assertThat(context).doesNotHaveBean(LocalLeaseStore.class);
                            assertThat(context).doesNotHaveBean(LocalRateLimitStore.class);
                        });
    }

    @Test
    void enablesRedisStoresForUppercaseProviderWithSurroundingWhitespace() {
        // 不走 withPropertyValues（它会 trim），用原始 MapPropertySource 注入带空白的值，
        // 验证“校验归一化、装配用原始值”是否真的会导致零 Bean。
        contextRunner
                .withInitializer(
                        context ->
                                context.getEnvironment()
                                        .getPropertySources()
                                        .addFirst(
                                                new org.springframework.core.env.MapPropertySource(
                                                        "whitespace-provider",
                                                        java.util.Map.of(
                                                                "shiyu.infrastructure.redis.provider",
                                                                " REDIS "))))
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(LettuceConnectionFactory.class);
                            assertThat(context).hasSingleBean(DistributedLeaseStore.class);
                            assertThat(context).hasSingleBean(RateLimitStore.class);
                            assertThat(context).hasSingleBean(IdempotencyStore.class);
                        });
    }

    @Test
    void fallsBackToLocalStoresForDisabledProvider() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.redis.provider=disabled")
                .run(
                        context -> {
                            assertThat(context).doesNotHaveBean(LettuceConnectionFactory.class);
                            assertThat(context).doesNotHaveBean(StringRedisTemplate.class);
                            assertThat(context).hasSingleBean(LocalLeaseStore.class);
                            assertThat(context).hasSingleBean(LocalRateLimitStore.class);
                            assertThat(context).hasSingleBean(IdempotencyStore.class);
                        });
    }

    @Test
    void fallsBackToLocalStoresWhenProviderIsMissing() {
        contextRunner.run(
                context -> {
                    assertThat(context).doesNotHaveBean(LettuceConnectionFactory.class);
                    assertThat(context).hasSingleBean(LocalLeaseStore.class);
                    assertThat(context).hasSingleBean(LocalRateLimitStore.class);
                    assertThat(context).hasSingleBean(IdempotencyStore.class);
                });
    }

    @Test
    void rejectsUnsupportedProvider() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.redis.provider=memcached")
                .run(context -> assertThat(context).hasFailed());
    }
}
