package com.shiyu.ai.common.thread.api;

import java.util.concurrent.ExecutorService;

/**
 * 线程池执行器工厂：按 {@link PoolType} 与池名创建新的 {@link ExecutorService}。
 *
 * <p>每次调用都新建一个执行器、不做缓存，复用与关闭由调用方负责（通常经
 * {@link ThreadPoolManager} 统一托管）。不同实现对同一类型的落点不同：平台线程、
 * 虚拟线程，或按类型分流；不支持的类型应显式抛异常而非静默降级。
 */
public interface ExecutorFactory {

    /**
     * 创建指定类型的执行器
     *
     * @param poolType 线程池类型
     * @param name 线程池名称
     * @return 线程池执行器
     */
    ExecutorService createExecutor(PoolType poolType, String name);
}
