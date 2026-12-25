package com.shiyu.ai.common.thread.config;

import com.shiyu.ai.common.thread.api.PoolType;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.Map;

/**
 * {@code shiyu.thread.*} 配置：托管线程池的指标/链路开关、默认池参数与命名池参数。
 * 命名池未单独配置的参数档位由工厂按池类型推导，{@link #defaultPool} 作为兜底配置。
 */
@Data
@ConfigurationProperties(prefix = "shiyu.thread")
public class ThreadingProperties {

    /** 是否启用指标收集 */
    private boolean metricsEnabled = false;

    /** 是否启用OpenTelemetry集成 */
    private boolean otelEnabled = false;

    /** 默认线程池配置 */
    private PoolProperties defaultPool = new PoolProperties();

    /** 命名线程池配置 */
    private Map<String, PoolProperties> pools = new HashMap<>();

    /**
     * 单个线程池的参数：类型决定工厂的建池档位，其余字段为覆盖项——
     * 核心/最大线程数为 -1（默认）或队列容量非正数时视为未配置，改用类型档位推导值；
     * 最大线程数最终不会小于核心线程数。虚拟并发上限非正数时视为未配置，
     * 回落默认池配置，仍未配置时用虚拟执行器的默认上限。
     */
    @Data
    public static class PoolProperties {

        /** 线程池类型 */
        private PoolType type = PoolType.DEFAULT;

        /** 核心线程数 */
        private int coreSize = -1;

        /** 最大线程数 */
        private int maxSize = -1;

        /** 线程空闲时间(秒) */
        private int keepAliveTime = 60;

        /** 队列容量 */
        private int queueCapacity = 100;

        /** 拒绝策略 */
        private RejectionPolicy rejectionPolicy = RejectionPolicy.CALLER_RUNS;

        /** 是否允许核心线程超时 */
        private boolean allowCoreThreadTimeOut = false;

        /** 线程名称前缀 */
        private String threadNamePrefix;

        /**
         * 虚拟线程执行器并发上限（信号量 bulkhead），仅虚拟类型池生效：
         * 同时执行任务体的并发不超过此值，超限任务在虚拟线程上等待。
         * 非正数（默认 0）表示未配置，回落默认池的此项，仍未配置时用
         * {@code VirtualExecutorFactory.DEFAULT_MAX_CONCURRENCY}（256）；
         * 非正数不表示不限流。
         */
        private int virtualConcurrencyLimit;
    }

    /** 队列满且线程达上限时的拒绝策略，建池时映射为 JDK 对应的拒绝处理器。 */
    public enum RejectionPolicy {
        /** 由调用线程执行该任务 */
        CALLER_RUNS,

        /** 抛出RejectedExecutionException */
        ABORT,

        /** 丢弃队列中最前面的任务，然后重新尝试执行任务 */
        DISCARD_OLDEST,

        /** 直接丢弃任务 */
        DISCARD
    }
}
