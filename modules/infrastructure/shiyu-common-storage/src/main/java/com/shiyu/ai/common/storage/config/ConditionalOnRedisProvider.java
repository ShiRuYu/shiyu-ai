package com.shiyu.ai.common.storage.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Conditional;

/**
 * 当归一化的 Redis provider 取值等于指定值时装配。
 * 用归一化值匹配，而不是 {@code @ConditionalOnProperty} 的原始值匹配：
 * provider=Redis 以前能通过 {@link RedisInfrastructureProperties#validate()}
 *（校验用归一化值），却装配不出任何 Bean（条件按原始值匹配不到 redis）。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Conditional(RedisProviderCondition.class)
public @interface ConditionalOnRedisProvider {

    /**
     * 期望的 provider 取值（归一化后比较），默认为 redis。
     *
     * @return 期望的 provider 取值。
     */
    String value() default "redis";
}
