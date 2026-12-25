package com.shiyu.ai.common.foundation.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.foundation.manager.ShutdownManager;
import com.shiyu.ai.common.foundation.utils.SpringUtils;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;

/**
 * 验证 foundation 自动配置真注册与退让语义：SpringUtils/ShutdownManager 经
 * ShiYuConfig 进容器且静态访问可用；应用自备 AsyncTaskExecutor/Validator 时
 * AsyncConfig/ValidatorConfig 退让，上下文装饰器 Bean 仍在；校验器关闭快速失败。
 */
class FoundationAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner();

    @Test
    void shiYuConfigRegistersSpringUtilsAndShutdownManager() {
        contextRunner
                .withConfiguration(AutoConfigurations.of(ShiYuConfig.class))
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(SpringUtils.class);
                            assertThat(context).hasSingleBean(ShutdownManager.class);
                            // Hutool 回调已把容器写进静态字段，静态访问可用
                            // （runner 传入的是断言包装上下文，不与真实容器比同一性）。
                            assertThat(SpringUtils.containsBean("springUtils")).isTrue();
                            assertThat(SpringUtils.context()).isNotNull();
                            assertThat(SpringUtils.getBean(SpringUtils.class))
                                    .isSameAs(context.getBean(SpringUtils.class));
                        });
    }

    @Test
    void asyncConfigRegistersExecutorAndDecoratorByDefault() {
        contextRunner
                .withConfiguration(AutoConfigurations.of(AsyncConfig.class))
                .run(
                        context -> {
                            assertThat(context).hasBean("taskExecutor");
                            assertThat(context).hasBean("shiyuAsyncExecutor");
                            assertThat(context).hasSingleBean(AsyncTaskExecutor.class);
                            assertThat(context).hasBean("shiyuContextTaskDecorator");
                            assertThat(context).hasSingleBean(TaskDecorator.class);
                        });
    }

    @Test
    void asyncConfigBacksOffWhenUserExecutorPresent() {
        contextRunner
                .withUserConfiguration(UserExecutorConfiguration.class)
                .withConfiguration(AutoConfigurations.of(AsyncConfig.class))
                .run(
                        context -> {
                            assertThat(context).doesNotHaveBean("shiyuAsyncExecutor");
                            assertThat(context).hasSingleBean(AsyncTaskExecutor.class);
                            assertThat(context.getBean(AsyncTaskExecutor.class))
                                    .isInstanceOf(SimpleAsyncTaskExecutor.class);
                            // 执行器退让后装饰器 Bean 仍在，供 Boot 执行器构建器组合。
                            assertThat(context).hasBean("shiyuContextTaskDecorator");
                        });
    }

    @Test
    void validatorConfigRegistersCollectAllValidatorByDefault() {
        contextRunner
                .withUserConfiguration(MessageSourceConfiguration.class)
                .withConfiguration(AutoConfigurations.of(ValidatorConfig.class))
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(Validator.class);
                            // 关闭快速失败：两个必填字段同时为空应收集到两条错误。
                            assertThat(
                                            context.getBean(Validator.class)
                                                    .validate(new TwoRequiredFields()))
                                    .hasSize(2);
                        });
    }

    @Test
    void validatorConfigBacksOffWhenUserValidatorPresent() {
        contextRunner
                .withUserConfiguration(
                        MessageSourceConfiguration.class, UserValidatorConfiguration.class)
                .withConfiguration(AutoConfigurations.of(ValidatorConfig.class))
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(Validator.class);
                            assertThat(context).doesNotHaveBean("validator");
                            assertThat(context).hasBean("userValidator");
                        });
    }

    /** 应用自备异步执行器样本。 */
    @Configuration(proxyBeanMethods = false)
    static class UserExecutorConfiguration {

        @Bean
        AsyncTaskExecutor userExecutor() {
            return new SimpleAsyncTaskExecutor();
        }
    }

    /** 校验器装配所需的消息源样本。 */
    @Configuration(proxyBeanMethods = false)
    static class MessageSourceConfiguration {

        @Bean
        MessageSource messageSource() {
            return new StaticMessageSource();
        }
    }

    /** 应用自备校验器样本。 */
    @Configuration(proxyBeanMethods = false)
    static class UserValidatorConfiguration {

        @Bean
        Validator userValidator() {
            return Validation.buildDefaultValidatorFactory().getValidator();
        }
    }

    /** 两个必填字段的校验样本。 */
    static class TwoRequiredFields {

        @NotNull private String first;

        @NotNull private String second;
    }
}
