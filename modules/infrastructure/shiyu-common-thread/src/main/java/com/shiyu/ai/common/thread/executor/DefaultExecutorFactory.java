package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.ExecutorFactory;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import java.util.concurrent.ExecutorService;

/**
 * 默认执行器工厂：按类型分流——虚拟线程池走虚拟线程工厂（JDK 21 基线，
 * 虚拟线程为标准 API，不做支持探测），其余走平台线程工厂按类型档位建池。
 */
public class DefaultExecutorFactory implements ExecutorFactory {

    /** 平台线程工厂，承接除虚拟线程池外的全部类型。 */
    private final ExecutorFactory platformExecutorFactory;
    /** 虚拟线程工厂，承接虚拟类型，带信号量并发上限。 */
    private final ExecutorFactory virtualExecutorFactory;

    /** 无配置构造：各池参数全部按类型档位推导，虚拟并发上限用默认值。 */
    public DefaultExecutorFactory() {
        this(null);
    }

    /**
     * 以托管线程池配置构造分流工厂，平台与虚拟两个子工厂在此装配。
     *
     * @param properties 托管线程池配置，传给平台线程工厂做参数覆盖、给虚拟线程
     *                   工厂查并发上限；可为 {@code null}，表示全部按类型档位推导
     */
    public DefaultExecutorFactory(ThreadingProperties properties) {
        this.platformExecutorFactory = new PlatformExecutorFactory(properties);
        this.virtualExecutorFactory = new VirtualExecutorFactory(properties);
    }

    /**
     * 按类型分流建池：{@code VIRTUAL} 建带并发上限的虚拟线程执行器，
     * 否则一律由平台线程工厂建池。
     *
     * @param poolType 线程池类型，决定线程模型与参数档位
     * @param name 池名，用于查配置覆盖项与线程命名
     * @return 新建的执行器，关闭由调用方负责
     */
    @Override
    public ExecutorService createExecutor(PoolType poolType, String name) {
        // 虚拟线程池使用虚拟线程工厂
        if (poolType == PoolType.VIRTUAL) {
            return virtualExecutorFactory.createExecutor(poolType, name);
        }

        // 其他情况使用平台线程工厂
        return platformExecutorFactory.createExecutor(poolType, name);
    }
}
