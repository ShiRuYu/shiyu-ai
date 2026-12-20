package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.ExecutorFactory;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import java.util.concurrent.ExecutorService;

/**
 * 默认执行器工厂：按类型分流——虚拟线程池且当前 JVM 支持时走虚拟线程工厂，
 * 其余（含 JVM 不支持虚拟线程时的虚拟类型请求）走平台线程工厂按类型档位建池。
 */
public class DefaultExecutorFactory implements ExecutorFactory {

    /** 平台线程工厂，承接除受支持的虚拟线程池外的全部类型。 */
    private final ExecutorFactory platformExecutorFactory;
    /** 虚拟线程工厂；当前 JVM 不支持虚拟线程时为 {@code null}。 */
    private final ExecutorFactory virtualExecutorFactory;

    /** 无配置构造：各池参数全部按类型档位推导。 */
    public DefaultExecutorFactory() {
        this(null);
    }

    /**
     * 以托管线程池配置构造分流工厂，平台与虚拟两个子工厂在此装配。
     *
     * @param properties 托管线程池配置，传给平台线程工厂做参数覆盖；可为 {@code null}，
     *                   表示全部按类型档位推导
     */
    public DefaultExecutorFactory(ThreadingProperties properties) {
        this.platformExecutorFactory = new PlatformExecutorFactory(properties);
        this.virtualExecutorFactory =
                VirtualExecutorFactory.isSupported() ? new VirtualExecutorFactory() : null;
    }

    /**
     * 按类型分流建池：{@code VIRTUAL} 且 JVM 支持虚拟线程时建虚拟线程执行器，
     * 否则一律由平台线程工厂建池（虚拟类型在不支持的 JVM 上会显式抛异常，
     * 不静默降级为平台线程）。
     *
     * @param poolType 线程池类型，决定线程模型与参数档位
     * @param name 池名，用于查配置覆盖项与线程命名
     * @return 新建的执行器，关闭由调用方负责
     */
    @Override
    public ExecutorService createExecutor(PoolType poolType, String name) {
        // 如果支持虚拟线程且请求的是虚拟线程池，则使用虚拟线程工厂
        if (virtualExecutorFactory != null && poolType == PoolType.VIRTUAL) {
            return virtualExecutorFactory.createExecutor(poolType, name);
        }

        // 其他情况使用平台线程工厂
        return platformExecutorFactory.createExecutor(poolType, name);
    }
}
