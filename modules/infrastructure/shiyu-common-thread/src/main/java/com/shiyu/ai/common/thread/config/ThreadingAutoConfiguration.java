package com.shiyu.ai.common.thread.config;

import com.shiyu.ai.common.foundation.factory.YmlPropertySourceFactory;
import com.shiyu.ai.common.thread.api.TaskDecorator;
import com.shiyu.ai.common.thread.api.ThreadPoolManager;
import com.shiyu.ai.common.thread.context.CompositeTaskDecorator;
import com.shiyu.ai.common.thread.context.ContextTaskDecorator;
import com.shiyu.ai.common.thread.executor.DefaultThreadPoolManager;
import com.shiyu.ai.common.thread.metrics.MicrometerExecutorBinder;
import com.shiyu.ai.common.thread.otel.OtelTaskDecorator;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Tracer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.PropertySource;

import java.util.ArrayList;
import java.util.List;

/**
 * 托管线程池自动配置：装配任务装饰链（身份上下文透传，开启时叠加 OpenTelemetry
 * 链路透传）与 {@link ThreadPoolManager}，并在开启指标时把各命名池的运行指标
 * 注册到 Micrometer。默认配置来自 classpath 下的 {@code application-thread-default.yml}，
 * 可被应用配置覆盖。各 Bean 均可退让：应用自备同名装饰链/指标生命周期、
 * 同类型管理器或 OpenTelemetry 装饰器时，本类对应 Bean 不装配。
 */
@AutoConfiguration
@EnableConfigurationProperties(ThreadingProperties.class)
@PropertySource(
        value = "classpath:application-thread-default.yml",
        factory = YmlPropertySourceFactory.class)
public class ThreadingAutoConfiguration {

    private static final Logger logger = LoggerFactory.getLogger(ThreadingAutoConfiguration.class);

    /**
     * 组装任务装饰链：身份上下文装饰始终在内层，OpenTelemetry 装饰 Bean 存在时
     * 叠加在外层（先恢复链路上下文、再恢复身份）。按名退让而非按类型：
     * {@link OtelTaskDecorator} 同为 {@link TaskDecorator}，按类型退让会被它
     * 误触发；应用以同名 Bean 即可整体替换装饰链，管理器按该名注入不受影响。
     *
     * @param otelDecorator 可选的链路透传装饰器，未开启 otel 时为空
     * @return 组合后的装饰器，供托管线程池在提交任务时统一套用
     */
    @Bean
    @ConditionalOnMissingBean(name = "threadTaskDecorator")
    public TaskDecorator threadTaskDecorator(ObjectProvider<OtelTaskDecorator> otelDecorator) {
        List<TaskDecorator> decorators = new ArrayList<>();
        decorators.add(new ContextTaskDecorator());
        otelDecorator.ifAvailable(decorators::add);
        return new CompositeTaskDecorator(decorators);
    }

    /**
     * 注册线程池管理器（应用未自备时）；容器关闭时回调其 {@code shutdownAll}
     * 逐池优雅停机。
     *
     * @param properties {@code shiyu.thread.*} 配置，含各命名池参数
     * @param taskDecorator 任务装饰链，提交到托管池的任务都会先经它包装
     * @return 线程池管理器
     */
    @Bean(destroyMethod = "shutdownAll")
    @ConditionalOnMissingBean(ThreadPoolManager.class)
    public ThreadPoolManager threadPoolManager(
            ThreadingProperties properties,
            @Qualifier("threadTaskDecorator") TaskDecorator taskDecorator) {
        logger.info("Creating managed worker thread pool manager");
        return new DefaultThreadPoolManager(properties, taskDecorator);
    }

    /**
     * 注册指标绑定生命周期：仅在 classpath 有 Micrometer、容器中有
     * {@code MeterRegistry} 且 {@code shiyu.thread.metrics-enabled=true} 时生效；
     * 启动时为每个已配置的命名池注册懒解析指标——只窥探已创建的池，未被业务
     * 取用的池不因绑定而提前创建，其指标先读 0、建池后自动读到真实值。
     * 按名退让而非按 {@link SmartLifecycle} 类型（容器中常有其它生命周期 Bean）。
     *
     * @param threadPoolManager 线程池管理器，按池名窥探已创建的执行器
     * @param meterRegistry 指标注册表
     * @param properties {@code shiyu.thread.*} 配置，提供要绑定的池名集合
     * @return 随容器启停的生命周期 Bean
     */
    @Bean
    @ConditionalOnMissingBean(name = "threadPoolMetricsLifecycle")
    @ConditionalOnClass(MeterRegistry.class)
    @ConditionalOnBean(MeterRegistry.class)
    @ConditionalOnProperty(
            prefix = "shiyu.thread",
            name = "metrics-enabled",
            havingValue = "true",
            matchIfMissing = false)
    public SmartLifecycle threadPoolMetricsLifecycle(
            ThreadPoolManager threadPoolManager,
            MeterRegistry meterRegistry,
            ThreadingProperties properties) {
        return new SmartLifecycle() {
            private volatile boolean running;

            /** 容器启动时为每个命名池绑定懒解析指标（不建池），并置运行标记。 */
            @Override
            public void start() {
                properties
                        .getPools()
                        .forEach(
                                (name, ignored) ->
                                        new MicrometerExecutorBinder(
                                                        () ->
                                                                threadPoolManager
                                                                        .findExecutor(name)
                                                                        .orElse(null),
                                                        name)
                                                .bindTo(meterRegistry));
                running = true;
                logger.info("Managed worker thread pool metrics enabled");
            }

            /** 容器停止时仅清运行标记；已注册的指标随注册表一同销毁，不逐个注销。 */
            @Override
            public void stop() {
                running = false;
            }

            /** 判断指标绑定是否已生效。
             *
             * @return 容器已启动并完成绑定时为 true，停止后为 false
             */
            @Override
            public boolean isRunning() {
                return running;
            }
        };
    }

    /**
     * 注册 OpenTelemetry 任务装饰器：仅在 classpath 有 Tracer、容器中有
     * {@code OpenTelemetry} 且 {@code shiyu.thread.otel-enabled=true} 时生效，
     * 之后会被 {@link #threadTaskDecorator} 叠进装饰链。应用已自备
     * {@link OtelTaskDecorator} 时按类型退让，装饰链改叠应用的那一个，
     * 避免同类型两 Bean 使注入不唯一。
     *
     * @param openTelemetry 容器中的 OpenTelemetry 实例，取名为 {@code shiyu-threading} 的 Tracer
     * @return 链路上下文透传装饰器
     */
    @Bean
    @ConditionalOnMissingBean(OtelTaskDecorator.class)
    @ConditionalOnClass(Tracer.class)
    @ConditionalOnBean(OpenTelemetry.class)
    @ConditionalOnProperty(
            prefix = "shiyu.thread",
            name = "otel-enabled",
            havingValue = "true",
            matchIfMissing = false)
    public OtelTaskDecorator otelTaskDecorator(OpenTelemetry openTelemetry) {
        logger.info("OpenTelemetry propagation enabled for managed worker threads");
        return new OtelTaskDecorator(openTelemetry.getTracer("shiyu-threading", "1.0.0"));
    }
}
