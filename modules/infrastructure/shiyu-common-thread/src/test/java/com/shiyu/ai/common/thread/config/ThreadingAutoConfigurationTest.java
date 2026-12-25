package com.shiyu.ai.common.thread.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.thread.api.TaskDecorator;
import com.shiyu.ai.common.thread.api.ThreadPoolManager;
import com.shiyu.ai.common.thread.context.ContextTaskDecorator;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 验证线程自动装配：无可观测后端时只创建一个受管线程池；应用自备同名装饰链
 * 时退让；开启指标时懒绑定——不为绑定提前创建闲置命名池，指标先读 0、
 * 建池后读到真实值。
 */
class ThreadingAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(ThreadingAutoConfiguration.class))
                    .withPropertyValues(
                            "shiyu.thread.metrics-enabled=false",
                            "shiyu.thread.otel-enabled=false",
                            "shiyu.thread.pools.knowledge-ingestion.type=IO_INTENSIVE",
                            "shiyu.thread.pools.knowledge-ingestion.core-size=2",
                            "shiyu.thread.pools.knowledge-ingestion.max-size=2");

    @Test
    void createsSingleManagedThreadPoolWithoutObservabilityBackends() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(ThreadPoolManager.class);
                    assertThat(context).hasSingleBean(TaskDecorator.class);
                    assertThat(context).doesNotHaveBean("otelTaskDecorator");
                    assertThat(
                                    context.getBean(ThreadPoolManager.class)
                                            .getExecutor("knowledge-ingestion"))
                            .isNotNull();
                });
    }

    @Test
    void backsOffWhenUserDefinesThreadTaskDecorator() {
        contextRunner
                .withUserConfiguration(UserDecoratorConfiguration.class)
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(TaskDecorator.class);
                            assertThat(context.getBean("threadTaskDecorator"))
                                    .isInstanceOf(ContextTaskDecorator.class);
                            assertThat(context).hasSingleBean(ThreadPoolManager.class);
                        });
    }

    @Test
    void metricsBindingDoesNotCreateIdlePools() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ThreadingAutoConfiguration.class))
                .withUserConfiguration(MeterRegistryConfiguration.class)
                .withPropertyValues(
                        "shiyu.thread.metrics-enabled=true",
                        "shiyu.thread.otel-enabled=false",
                        "shiyu.thread.pools.async.core-size=2",
                        "shiyu.thread.pools.async.max-size=2")
                .run(
                        context -> {
                            ThreadPoolManager manager = context.getBean(ThreadPoolManager.class);
                            MeterRegistry registry = context.getBean(MeterRegistry.class);

                            // 指标已注册但闲置池未被提前创建，读数为 0。
                            Gauge coreSize =
                                    registry.find("executor.async.core.pool.size").gauge();
                            assertThat(coreSize).isNotNull();
                            assertThat(coreSize.value()).isZero();
                            assertThat(manager.findExecutor("async")).isEmpty();

                            // 业务建池后同一 Gauge 读到真实值。
                            manager.getExecutor("async");
                            assertThat(manager.findExecutor("async")).isPresent();
                            assertThat(coreSize.value()).isPositive();
                        });
    }

    /** 应用自备同名装饰链样本。 */
    @Configuration(proxyBeanMethods = false)
    static class UserDecoratorConfiguration {

        @Bean(name = "threadTaskDecorator")
        TaskDecorator userThreadTaskDecorator() {
            return new ContextTaskDecorator();
        }
    }

    /** 指标注册表样本。 */
    @Configuration(proxyBeanMethods = false)
    static class MeterRegistryConfiguration {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }
}
