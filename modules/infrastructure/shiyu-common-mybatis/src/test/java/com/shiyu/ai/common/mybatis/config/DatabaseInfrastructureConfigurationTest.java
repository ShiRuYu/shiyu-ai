package com.shiyu.ai.common.mybatis.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 验证 数据库 Infrastructure Configuration 相关功能、边界条件、异常路径和协作行为。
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
