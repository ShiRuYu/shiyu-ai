package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.ExecutorFactory;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 平台线程执行器工厂：按类型档位建 {@link ThreadPoolExecutor}（默认/CPU 密集/
 * IO 密集/调度/优先级，自定义类型按默认档位），档位参数可被命名池配置逐项覆盖，
 * 未覆盖项按 CPU 核数推导。虚拟类型在此显式抛异常，不静默降级为平台线程。
 */
public class PlatformExecutorFactory implements ExecutorFactory {

    /** 托管线程池配置；为 {@code null} 时全部按类型档位推导。 */
    private final ThreadingProperties properties;

    /** 无配置构造：各池参数全部按类型档位推导。 */
    public PlatformExecutorFactory() {
        this(null);
    }

    /**
     * 以托管线程池配置构造平台线程工厂，建池时按池名查参数覆盖项。
     *
     * @param properties 托管线程池配置；可为 {@code null}，表示全部按类型档位推导
     */
    public PlatformExecutorFactory(ThreadingProperties properties) {
        this.properties = properties;
    }

    /**
     * 按类型档位新建平台线程池：CPU 密集型核心/最大均为核数、队列 50；
     * IO 密集型最大为核心两倍、队列 200；调度型为可移除已取消任务的调度池；
     * 优先级型用优先级阻塞队列；默认与自定义型核心为核数一半（至少 2）、队列 100。
     * 以上均可被该池名的配置覆盖。
     *
     * @param poolType 线程池类型
     * @param name 池名，用于查配置覆盖项与线程命名
     * @return 新建的执行器，关闭由调用方负责
     * @throws UnsupportedOperationException 类型为虚拟线程池时，本工厂不做静默降级
     */
    @Override
    public ExecutorService createExecutor(PoolType poolType, String name) {
        switch (poolType) {
            case DEFAULT:
                return createDefaultExecutor(name);
            case CPU_INTENSIVE:
                return createCpuIntensiveExecutor(name);
            case IO_INTENSIVE:
                return createIoIntensiveExecutor(name);
            case SCHEDULED:
                return createScheduledExecutor(name);
            case PRIORITY:
                return createPriorityExecutor(name);
            case VIRTUAL:
                // 平台线程工厂不支持虚拟线程：静默回落到平台线程会让调用方误以为拿到的是虚拟线程，
                // 必须显式失败，需要虚拟线程请使用 VirtualExecutorFactory 或 DefaultExecutorFactory。
                throw new UnsupportedOperationException("平台线程工厂不支持虚拟线程");
            case CUSTOM:
            default:
                return createDefaultExecutor(name);
        }
    }

    /**
     * 创建默认线程池
     *
     * @param name 线程池名称
     * @return 线程池执行器
     */
    private ExecutorService createDefaultExecutor(String name) {
        int corePoolSize =
                coreSize(name, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
        int maximumPoolSize =
                maxSize(name, Math.max(corePoolSize, Runtime.getRuntime().availableProcessors()));
        long keepAliveTime = keepAlive(name);

        ThreadPoolExecutor executor =
                new ThreadPoolExecutor(
                        corePoolSize,
                        maximumPoolSize,
                        keepAliveTime,
                        TimeUnit.SECONDS,
                        new LinkedBlockingQueue<>(queueCapacity(name, 100)),
                        new NamedThreadFactory(threadName(name)),
                        rejectionHandler(name));
        executor.allowCoreThreadTimeOut(allowCoreThreadTimeOut(name));
        return executor;
    }

    /**
     * 创建CPU密集型任务线程池
     *
     * @param name 线程池名称
     * @return 线程池执行器
     */
    private ExecutorService createCpuIntensiveExecutor(String name) {
        int corePoolSize = coreSize(name, Runtime.getRuntime().availableProcessors());
        int maximumPoolSize = maxSize(name, corePoolSize);

        return new ThreadPoolExecutor(
                corePoolSize,
                maximumPoolSize,
                0L,
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(queueCapacity(name, 50)),
                new NamedThreadFactory(threadName(name) + "-cpu"),
                rejectionHandler(name));
    }

    /**
     * 创建IO密集型任务线程池
     *
     * @param name 线程池名称
     * @return 线程池执行器
     */
    private ExecutorService createIoIntensiveExecutor(String name) {
        int corePoolSize = coreSize(name, Runtime.getRuntime().availableProcessors());
        int maximumPoolSize = maxSize(name, corePoolSize * 2);
        long keepAliveTime = keepAlive(name);

        ThreadPoolExecutor executor =
                new ThreadPoolExecutor(
                        corePoolSize,
                        maximumPoolSize,
                        keepAliveTime,
                        TimeUnit.SECONDS,
                        new LinkedBlockingQueue<>(queueCapacity(name, 200)),
                        new NamedThreadFactory(threadName(name) + "-io"),
                        rejectionHandler(name));
        executor.allowCoreThreadTimeOut(allowCoreThreadTimeOut(name));
        return executor;
    }

    /**
     * 创建调度任务线程池
     *
     * @param name 线程池名称
     * @return 调度线程池执行器
     */
    private ScheduledThreadPoolExecutor createScheduledExecutor(String name) {
        ScheduledThreadPoolExecutor executor =
                new ScheduledThreadPoolExecutor(
                        coreSize(name, Math.max(2, Runtime.getRuntime().availableProcessors() / 2)),
                        new NamedThreadFactory(threadName(name) + "-scheduled"));
        // 设置移除已取消任务的策略
        executor.setRemoveOnCancelPolicy(true);
        executor.setRejectedExecutionHandler(rejectionHandler(name));
        return executor;
    }

    /**
     * 创建优先级任务线程池
     *
     * @param name 线程池名称
     * @return 线程池执行器
     */
    private ExecutorService createPriorityExecutor(String name) {
        int corePoolSize =
                coreSize(name, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
        int maximumPoolSize =
                maxSize(name, Math.max(corePoolSize, Runtime.getRuntime().availableProcessors()));

        return new ThreadPoolExecutor(
                corePoolSize,
                maximumPoolSize,
                60L,
                TimeUnit.SECONDS,
                new PriorityBlockingQueue<>(100),
                new NamedThreadFactory(threadName(name) + "-priority"),
                rejectionHandler(name));
    }

    private ThreadingProperties.PoolProperties pool(String name) {
        if (properties == null) return null;
        return properties.getPools().getOrDefault(name, properties.getDefaultPool());
    }

    private int coreSize(String name, int fallback) {
        ThreadingProperties.PoolProperties pool = pool(name);
        return pool != null && pool.getCoreSize() > 0 ? pool.getCoreSize() : Math.max(1, fallback);
    }

    private int maxSize(String name, int fallback) {
        ThreadingProperties.PoolProperties pool = pool(name);
        int configured = pool != null && pool.getMaxSize() > 0 ? pool.getMaxSize() : fallback;
        return Math.max(coreSize(name, fallback), configured);
    }

    private long keepAlive(String name) {
        ThreadingProperties.PoolProperties pool = pool(name);
        return pool == null ? 60L : Math.max(0, pool.getKeepAliveTime());
    }

    private int queueCapacity(String name, int fallback) {
        ThreadingProperties.PoolProperties pool = pool(name);
        return pool != null && pool.getQueueCapacity() > 0 ? pool.getQueueCapacity() : fallback;
    }

    private boolean allowCoreThreadTimeOut(String name) {
        ThreadingProperties.PoolProperties pool = pool(name);
        return pool != null && pool.isAllowCoreThreadTimeOut() && keepAlive(name) > 0;
    }

    private String threadName(String name) {
        ThreadingProperties.PoolProperties pool = pool(name);
        return pool != null
                        && pool.getThreadNamePrefix() != null
                        && !pool.getThreadNamePrefix().isBlank()
                ? pool.getThreadNamePrefix()
                : name;
    }

    private java.util.concurrent.RejectedExecutionHandler rejectionHandler(String name) {
        ThreadingProperties.PoolProperties pool = pool(name);
        ThreadingProperties.RejectionPolicy policy =
                pool == null
                        ? ThreadingProperties.RejectionPolicy.CALLER_RUNS
                        : pool.getRejectionPolicy();
        if (policy == null) policy = ThreadingProperties.RejectionPolicy.CALLER_RUNS;
        java.util.concurrent.RejectedExecutionHandler delegate =
                switch (policy) {
                    case ABORT -> new ThreadPoolExecutor.AbortPolicy();
                    case DISCARD -> new ThreadPoolExecutor.DiscardPolicy();
                    case DISCARD_OLDEST -> new ThreadPoolExecutor.DiscardOldestPolicy();
                    case CALLER_RUNS -> new ThreadPoolExecutor.CallerRunsPolicy();
                };
        // 饱和先记日志（池名/队列深度）再按原策略处理，DISCARD 类不再静默丢任务。
        return new LoggingRejectedExecutionHandler(name, delegate);
    }

    /**
     * 命名线程工厂：线程名为 {@code shiyu-<池名>-thread-<序号>}，序号从 1 递增；
     * 线程为非守护、普通优先级，池不关闭会阻止 JVM 退出。
     */
    private static class NamedThreadFactory implements ThreadFactory {
        private final AtomicInteger threadNumber = new AtomicInteger(1);
        /** 线程名前缀，已拼为 {@code shiyu-<池名>-thread-}。 */
        private final String namePrefix;

        NamedThreadFactory(String namePrefix) {
            this.namePrefix = "shiyu-" + namePrefix + "-thread-";
        }

        /**
         * 新建一个带递增序号命名的非守护线程，尚未启动。
         *
         * @param r 线程要执行的任务
         * @return 新建线程
         */
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, namePrefix + threadNumber.getAndIncrement());
            t.setDaemon(false);
            t.setPriority(Thread.NORM_PRIORITY);
            return t;
        }
    }
}
