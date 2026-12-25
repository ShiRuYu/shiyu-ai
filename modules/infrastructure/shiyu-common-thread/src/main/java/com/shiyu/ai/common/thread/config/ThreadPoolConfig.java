package com.shiyu.ai.common.thread.config;

import com.shiyu.ai.common.foundation.config.AsyncConfig;
import com.shiyu.ai.common.foundation.utils.Threads;
import com.shiyu.ai.common.thread.context.ContextAwareRunnable;
import com.shiyu.ai.common.thread.context.ContextPropagatingScheduledExecutorService;
import com.shiyu.ai.common.thread.executor.LoggingRejectedExecutionHandler;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.concurrent.CustomizableThreadFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Spring 任务执行器装配：按 {@code thread-pool.*} 配置注册名为
 * {@code threadPoolTaskExecutor} 的 {@link ThreadPoolTaskExecutor}（仅
 * {@code thread-pool.enabled=true} 时）与名为 {@code scheduledExecutorService}
 * 的调度执行器。任务执行器队列满时由提交线程自己执行（CallerRuns），不丢任务；
 * 调度执行器拒绝时记 warn 并抛 {@code RejectedExecutionException}（Abort）——
 * 调度池队列无界，拒绝只发生在已关闭时，CallerRuns/Discard 在此都只会静默
 * 丢弃任务（周期任务无声消失、Future 永不完成），Abort 让提交者显式感知。
 * 两者都带身份传播：提交时捕获租户/用户/MDC 快照，池线程执行时安装、
 * 结束后还原，避免池线程滞留首个请求用户串话、或完全拿不到提交者身份。
 *
 * <p>与 {@link ThreadingAutoConfiguration} 的托管线程池相互独立：本类服务于
 * Spring 的 {@code @Async}/调度注入，那边服务于按名取池的业务代码。
 *
 * <p>本类是自动配置（登记于 {@code AutoConfiguration.imports}），排在 Boot
 * {@link TaskExecutionAutoConfiguration} 之后、foundation {@link AsyncConfig}
 * 之前：不抢占 Boot 按 {@code spring.task.execution.*} 装配的执行器，显式
 * 开启的 {@code threadPoolTaskExecutor} 则先于 AsyncConfig 的兜底池注册，
 * 使其退让。两 Bean 都按名退让，应用自备同名 Bean 时不装配。调度执行器
 * 默认注册（有业务按 {@code scheduledExecutorService} 名强制注入，不能用
 * {@code thread-pool.enabled} 门控），但可被同名 Bean 整体替换。
 */
@AutoConfiguration(
        after = TaskExecutionAutoConfiguration.class,
        before = AsyncConfig.class)
@EnableConfigurationProperties(ThreadPoolProperties.class)
public class ThreadPoolConfig {

    /**
     * 注册 Spring 异步任务执行器；核心/最大线程数未配置（非正数）时分别按
     * CPU 核数+1 与其两倍推导，队列容量与空闲回收时间直接取配置。
     *
     * @param threadPoolProperties {@code thread-pool.*} 配置
     * @return 尚未初始化的执行器，由 Spring 容器完成初始化与关闭
     */
    @Bean(name = "threadPoolTaskExecutor")
    @ConditionalOnProperty(prefix = "thread-pool", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(name = "threadPoolTaskExecutor")
    public ThreadPoolTaskExecutor threadPoolTaskExecutor(
            ThreadPoolProperties threadPoolProperties) {
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(
                threadPoolProperties.getCorePoolSize() > 0
                        ? threadPoolProperties.getCorePoolSize()
                        : cores + 1);
        executor.setMaxPoolSize(
                threadPoolProperties.getMaxPoolSize() > 0
                        ? threadPoolProperties.getMaxPoolSize()
                        : (cores + 1) * 2);
        executor.setQueueCapacity(threadPoolProperties.getQueueCapacity());
        executor.setKeepAliveSeconds(threadPoolProperties.getKeepAliveSeconds());
        executor.setRejectedExecutionHandler(
                new LoggingRejectedExecutionHandler(
                        "threadPoolTaskExecutor", new ThreadPoolExecutor.CallerRunsPolicy()));
        executor.setTaskDecorator(task -> new ContextAwareRunnable(task, false));
        return executor;
    }

    /**
     * 注册调度执行器：核心线程数未配置时取 CPU 核数+1，线程为守护线程、
     * 名以 {@code schedule-pool-} 开头；任务异常经 {@code afterExecute} 打印日志，
     * 避免周期任务静默失败。拒绝策略为带 warn 日志的 Abort（见类注释）。
     * 容器关闭时经 {@code destroyMethod} 调 {@code shutdown} 优雅停机，不依赖
     * Spring 对 {@code close}/{@code shutdown} 的销毁方法推断。应用已自备同名
     * Bean 时退让（按名而非按类型：注入方以该名限定，异名调度器不能替代）。
     */
    @Bean(name = "scheduledExecutorService", destroyMethod = "shutdown")
    @ConditionalOnMissingBean(name = "scheduledExecutorService")
    protected ScheduledExecutorService scheduledExecutorService(
            ThreadPoolProperties threadPoolProperties) {
        int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
        int scheduledCoreSize =
                threadPoolProperties.getScheduledCorePoolSize() > 0
                        ? threadPoolProperties.getScheduledCorePoolSize()
                        : cores + 1;
        CustomizableThreadFactory threadFactory = new CustomizableThreadFactory("schedule-pool-");
        threadFactory.setDaemon(true);
        ScheduledThreadPoolExecutor executor =
                new ScheduledThreadPoolExecutor(
                        scheduledCoreSize,
                        threadFactory,
                        new LoggingRejectedExecutionHandler(
                                "scheduledExecutorService",
                                new ThreadPoolExecutor.AbortPolicy())) {
                    /**
                     * 任务执行后钩子：把任务抛出的异常（或 Future 中包装的异常）打印到日志，
                     * 否则提交后无人取结果的调度任务失败了也无迹可查。
                     *
                     * @param r 刚执行完的任务
                     * @param t 任务抛出的异常，无异常时为 {@code null}
                     */
                    @Override
                    protected void afterExecute(Runnable r, Throwable t) {
                        super.afterExecute(r, t);
                        Threads.printException(r, t);
                    }
                };
        return new ContextPropagatingScheduledExecutorService(executor);
    }
}
