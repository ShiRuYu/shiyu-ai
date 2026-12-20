package com.shiyu.ai.common.foundation.module;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * 验证业务模块条件装配：缺失配置时按 matchIfMissing 启停、标准属性与环境变量式属性都生效、非法布尔与模块 ID 被拒。
 */
class BusinessModuleConditionTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(EnabledModule.class, DisabledByDefaultModule.class);

    @Test
    void enablesWhenMissingAndMatchIfMissingIsTrue() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(EnabledModule.class));
    }

    @Test
    void disablesWhenMissingAndMatchIfMissingIsFalse() {
        contextRunner.run(context -> assertThat(context).doesNotHaveBean(DisabledByDefaultModule.class));
    }

    @Test
    void honorsCanonicalProperty() {
        contextRunner
                .withPropertyValues("shiyu.modules.enabled.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(EnabledModule.class));
    }

    @Test
    void honorsEnvironmentVariableStyleProperty() {
        contextRunner
                .withPropertyValues("SHIYU_MODULE_ENABLED_ENABLED=false")
                .run(context -> assertThat(context).doesNotHaveBean(EnabledModule.class));
    }

    @Test
    void rejectsInvalidBoolean() {
        contextRunner
                .withPropertyValues("shiyu.modules.enabled.enabled=maybe")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void rejectsInvalidModuleId() {
        assertThatThrownBy(
                        () ->
                                BusinessModuleDescriptor.of(
                                        "Education_Module", "教育", "/api/education", "edu:"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * 条件装配测试样本：声明为默认启用的业务模块。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBusinessModule(value = "enabled", matchIfMissing = true)

    static class EnabledModule {}

    /**
     * 条件装配测试样本：声明为默认禁用的业务模块。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnBusinessModule(value = "disabled-by-default", matchIfMissing = false)

    static class DisabledByDefaultModule {}
}
