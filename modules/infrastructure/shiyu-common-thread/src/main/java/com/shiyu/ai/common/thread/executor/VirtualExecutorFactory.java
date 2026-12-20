package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.ExecutorFactory;
import com.shiyu.ai.common.thread.api.PoolType;

import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * 虚拟线程执行器工厂：虚拟/默认/IO 密集/自定义类型建每任务一虚拟线程的执行器
 * （线程名 {@code shiyu-<池名>-virtual-<序号>}）；CPU 密集、调度、优先级类型
 * 不适合虚拟线程，转交平台线程工厂。当前 JVM 不支持虚拟线程时显式抛异常。
 */
public class VirtualExecutorFactory implements ExecutorFactory {

    /**
     * 检查当前JVM是否支持虚拟线程
     *
     * @return 是否支持虚拟线程
     */
    public static boolean isSupported() {
        try {
            Class<?> threadBuilderClass = Class.forName("java.lang.Thread$Builder");
            Method ofVirtualMethod = Thread.class.getMethod("ofVirtual");
            return ofVirtualMethod != null;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 按类型分流建池：虚拟/默认/IO 密集/自定义建虚拟线程执行器（无池大小与队列概念，
     * 每任务一线程）；CPU 密集/调度/优先级转交平台线程工厂按其档位建池。
     *
     * @param poolType 线程池类型
     * @param name 池名，用于虚拟线程命名（转交平台工厂时用于查配置与命名）
     * @return 新建的执行器，关闭由调用方负责
     * @throws UnsupportedOperationException 当前 JVM 不支持虚拟线程（需 Java 21+）时
     */
    @Override
    public ExecutorService createExecutor(PoolType poolType, String name) {
        if (!isSupported()) {
            throw new UnsupportedOperationException("当前JVM不支持虚拟线程，请使用Java 21或更高版本");
        }

        switch (poolType) {
            case VIRTUAL:
                return createVirtualExecutor(name);
            case DEFAULT:
                // 默认使用虚拟线程实现
                return createVirtualExecutor(name);
            case CPU_INTENSIVE:
                // CPU密集型任务仍然使用平台线程
                return new PlatformExecutorFactory().createExecutor(poolType, name);
            case IO_INTENSIVE:
                // IO密集型任务非常适合虚拟线程
                return createVirtualExecutor(name);
            case SCHEDULED:
                // 调度任务仍然使用平台线程
                return new PlatformExecutorFactory().createExecutor(poolType, name);
            case PRIORITY:
                // 优先级任务使用平台线程
                return new PlatformExecutorFactory().createExecutor(poolType, name);
            case CUSTOM:
            default:
                return createVirtualExecutor(name);
        }
    }

    /**
     * 创建虚拟线程执行器
     *
     * @param name 线程池名称
     * @return 虚拟线程执行器
     */
    private ExecutorService createVirtualExecutor(String name) {
        // 使用官方推荐的API创建虚拟线程池
        ThreadFactory factory = Thread.ofVirtual().name("shiyu-" + name + "-virtual-", 0).factory();
        return Executors.newThreadPerTaskExecutor(factory);
    }
}
