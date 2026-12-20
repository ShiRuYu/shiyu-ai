package com.shiyu.ai.common.thread.api;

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
