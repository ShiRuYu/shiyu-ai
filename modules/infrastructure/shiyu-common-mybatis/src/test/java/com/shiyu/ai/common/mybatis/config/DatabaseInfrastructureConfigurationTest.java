package com.shiyu.ai.common.mybatis.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 验证数据库基础设施装配：无校验器 Bean 时属性可加载、未知 provider 启动即失败。
 */
class DatabaseInfrastructureConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(DatabaseInfrastructureConfiguration.class);

    @Test
    void loadsPropertiesWithoutValidatorBean() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.database.provider=postgresql")
                .run(
                        context -> {
                            assertThat(context)
                                    .hasSingleBean(DatabaseInfrastructureProperties.class);
                            assertThat(context)
                                    .doesNotHaveBean("databaseProviderValidator");
                            assertThat(
                                            context
                                                    .getBean(DatabaseInfrastructureProperties.class)
                                                    .normalizedProvider())
                                    .isEqualTo("postgresql");
                        });
    }

    @Test
    void rejectsUnknownProviderAtStartup() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.database.provider=oracle")
                .run(
                        context -> {
                            assertThat(context)
                                    .hasFailed()
                                    .getFailure()
                                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                                    .hasStackTraceContaining("oracle");
                        });
    }
}
