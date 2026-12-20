package com.shiyu.ai.common.thread.config;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code thread-pool.*} 配置：供 {@link ThreadPoolConfig} 装配 Spring 任务执行器与
 * 调度执行器。线程数类字段为 0（默认）表示未配置，由装配处按 CPU 核数推导。
 */
@Data
@ConfigurationProperties(prefix = "thread-pool")
public class ThreadPoolProperties {
    /**
     * 是否注册 {@code threadPoolTaskExecutor}；为 {@code false} 时不装配该 Bean。
     */
    private boolean enabled;
    /**
     * 核心线程数；非正数表示未配置，装配时取 CPU 核数+1。
     */
    private int corePoolSize;
    /**
     * 最大线程数；非正数表示未配置，装配时取核心线程数推导值的两倍。
     */
    private int maxPoolSize;
    /**
     * 任务队列容量，默认 1024；队列满且线程达上限时由提交线程自己执行。
     */
    private int queueCapacity = 1024;
    /**
     * 非核心线程空闲回收时间（秒），默认 60。
     */
    private int keepAliveSeconds = 60;
    /**
     * 调度执行器核心线程数；非正数表示未配置，装配时取 CPU 核数+1。
     */
    private int scheduledCorePoolSize;
}
