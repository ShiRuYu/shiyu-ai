package com.shiyu.ai.common.mybatis.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证数据库配置属性：默认 H2 且 provider 归一化、未知 provider 在校验与启动校验时均被拒。
 */
class DatabaseInfrastructurePropertiesTest {

    @Test
    void defaultsToH2AndNormalizesProvider() {
        DatabaseInfrastructureProperties properties = new DatabaseInfrastructureProperties();

        assertThat(properties.getProvider()).isEqualTo("h2");
        properties.setProvider(" PostgreSQL ");
        assertThat(properties.normalizedProvider()).isEqualTo("postgresql");
    }

    @Test
    void rejectsUnknownProvider() {
        DatabaseInfrastructureProperties properties = new DatabaseInfrastructureProperties();
        properties.setProvider("oracle");

        assertThatThrownBy(properties::validate)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("oracle");
    }

    @Test
    void validateOnStartupRejectsUnknownProvider() {
        DatabaseInfrastructureProperties properties = new DatabaseInfrastructureProperties();
        properties.setProvider("oracle");

        assertThatThrownBy(properties::validateOnStartup)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("oracle");
    }

    @Test
    void validateOnStartupAcceptsSupportedProvider() {
        DatabaseInfrastructureProperties properties = new DatabaseInfrastructureProperties();
        properties.setProvider("mysql");

        properties.validateOnStartup();
    }
}
