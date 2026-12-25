package com.shiyu.ai.common.thread.api;

import java.util.Optional;
import java.util.concurrent.ExecutorService;

/**
 * 线程池管理器：按池名/类型取得可复用的执行器，同一池只创建一次并缓存，
 * 返回的执行器已套上任务装饰（如身份上下文透传）。
 *
 * <p>调用方不应自行关闭取得的执行器，生命周期由管理器统一回收。
 */
public interface ThreadPoolManager {

    /**
     * 按池名取得执行器，类型取该池在配置中声明的类型，未配置时用默认类型。
     *
     * @param name 池名，与配置 {@code shiyu.thread.pools} 的键对应
     * @return 该池的执行器，首次访问时创建并缓存
     */
    ExecutorService getExecutor(String name);

    /**
     * 按池名窥探已创建的执行器，不触发创建：池尚未被任何调用方取用时返回空。
     * 供指标绑定等只读观察方使用，避免为观测而提前建池。默认实现无法窥探，
     * 一律返回空；能区分已建/未建的实现应覆写。
     *
     * @param name 池名，与 {@link #getExecutor(String)} 的口径一致
     * @return 已创建的执行器，未创建时为空
     */
    default Optional<ExecutorService> findExecutor(String name) {
        return Optional.empty();
    }

    /**
     * 获取指定类型的线程池执行器
     *
     * @param poolType 线程池类型
     * @return 线程池执行器
     */
    ExecutorService getExecutor(PoolType poolType);

    /**
     * 获取指定名称的线程池执行器
     *
     * @param poolType 线程池类型
     * @param name 线程池名称
     * @return 线程池执行器
     */
    ExecutorService getExecutor(PoolType poolType, String name);

    /**
     * 获取默认线程池执行器
     *
     * @return 默认线程池执行器
     */
    ExecutorService getDefaultExecutor();
}
