package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证 Redis 配置：禁用时不要求连接信息、启用时用配置前缀并归一化键、未知 provider 与缺失 URL 校验失败。
 */
class RedisInfrastructurePropertiesTest {

    @Test
    void disabledProviderDoesNotRequireConnectionDetails() {
        RedisInfrastructureProperties properties = new RedisInfrastructureProperties();

        assertThat(properties.normalizedProvider()).isEqualTo("disabled");
        assertThat(properties.key("tenant", "lock")).isEqualTo("shiyu:tenant:lock");
    }

    @Test
    void redisProviderUsesConfiguredPrefixAndNormalizesKeys() {
        RedisInfrastructureProperties properties = new RedisInfrastructureProperties();
        properties.setProvider(" Redis ");
        properties.setKeyPrefix("app");

        assertThat(properties.normalizedProvider()).isEqualTo("redis");
        assertThat(properties.key("tenant/1", "lock/1")).isEqualTo("app:tenant/1:lock/1");
    }

    @Test
    void validationRejectsUnknownProviderAndMissingUrl() {
        RedisInfrastructureProperties properties = new RedisInfrastructureProperties();
        properties.setProvider("memcached");
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);

        properties.setProvider("redis");
        properties.setUrl(" ");
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);
    }
}
