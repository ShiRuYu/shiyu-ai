package com.shiyu.ai.common.thread.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/**
 * 验证 ThreadPoolConfig 作为自动配置的退让语义：调度执行器默认注册（业务按名
 * 强制注入），任务执行器仅 {@code thread-pool.enabled=true} 时注册；应用自备
 * 同名 Bean 时两者都退让，不产生同名冲突。
 */
class ThreadPoolConfigAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ThreadPoolConfig.class));

    @Test
    void scheduledExecutorRegisteredByDefaultTaskExecutorOnlyWhenEnabled() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasBean("scheduledExecutorService");
                    assertThat(context).doesNotHaveBean("threadPoolTaskExecutor");
                });

        contextRunner
                .withPropertyValues("thread-pool.enabled=true")
                .run(
                        context -> {
                            assertThat(context).hasBean("scheduledExecutorService");
                            assertThat(context).hasBean("threadPoolTaskExecutor");
                        });
    }

    @Test
    void backsOffWhenUserDefinesSameNameBeans() {
        contextRunner
                .withUserConfiguration(UserExecutorConfiguration.class)
                .withPropertyValues("thread-pool.enabled=true")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(ScheduledExecutorService.class);
                            assertThat(
                                            context.getBean(
                                                    "scheduledExecutorService",
                                                    ScheduledExecutorService.class))
                                    .isSameAs(
                                            context.getBean(ScheduledExecutorService.class));
                            assertThat(context).hasSingleBean(ThreadPoolTaskExecutor.class);
                            assertThat(
                                            context.getBean(
                                                    "threadPoolTaskExecutor",
                                                    ThreadPoolTaskExecutor.class)
                                                    .getThreadNamePrefix())
                                    .isEqualTo("user-");
                        });
    }

    /** 应用自备同名执行器样本。 */
    @Configuration(proxyBeanMethods = false)
    static class UserExecutorConfiguration {

        @Bean(name = "scheduledExecutorService", destroyMethod = "shutdown")
        ScheduledExecutorService userScheduledExecutorService() {
            return Executors.newSingleThreadScheduledExecutor();
        }

        @Bean(name = "threadPoolTaskExecutor")
        ThreadPoolTaskExecutor userThreadPoolTaskExecutor() {
            ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
            executor.setThreadNamePrefix("user-");
            return executor;
        }
    }
}
