package com.shiyu.ai.common.storage.config;

import java.util.Map;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * 按归一化后的 Redis provider 取值决定是否装配，与
 * {@link RedisInfrastructureProperties#normalizeProvider(String)} 共用同一归一化逻辑。
 */
public final class RedisProviderCondition extends SpringBootCondition {

    private static final String PROPERTY_NAME = "shiyu.infrastructure.redis.provider";

    @Override
    public ConditionOutcome getMatchOutcome(
            ConditionContext context, AnnotatedTypeMetadata metadata) {
        Map<String, Object> attributes =
                metadata.getAnnotationAttributes(ConditionalOnRedisProvider.class.getName());
        if (attributes == null) {
            return ConditionOutcome.noMatch("缺少 Redis provider 条件注解属性");
        }
        String required = (String) attributes.get("value");
        String normalized =
                RedisInfrastructureProperties.normalizeProvider(
                        context.getEnvironment().getProperty(PROPERTY_NAME));
        if (required.equals(normalized)) {
            return ConditionOutcome.match("Redis provider 已选: " + normalized);
        }
        return ConditionOutcome.noMatch(
                "Redis provider 为 " + normalized + "，需要 " + required);
    }
}
