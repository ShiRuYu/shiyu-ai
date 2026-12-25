package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.ExecutorFactory;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * 虚拟线程执行器工厂：虚拟/默认/IO 密集/自定义类型建每任务一虚拟线程的执行器
 * （线程名 {@code shiyu-<池名>-virtual-<序号>}）；CPU 密集、调度、优先级类型
 * 不适合虚拟线程，转交平台线程工厂。项目基线为 JDK 21，虚拟线程为标准 API，
 * 不再做反射探测。
 *
 * <p>虚拟线程本身无池上限，任务洪峰会无界并发打向下游（数据库连接、远程调用等），
 * 故每个虚拟执行器外套信号量 bulkhead：同时真正执行任务体的并发不超过上限
 * （默认 {@link #DEFAULT_MAX_CONCURRENCY}，可经
 * {@code shiyu.thread.pools.<池名>.virtual-concurrency-limit} 配置，未配置时
 * 回落 {@code shiyu.thread.default-pool.virtual-concurrency-limit}，仍未配置用
 * 默认值），超限任务在自己的虚拟线程上停车等待许可，不阻塞提交线程、不拒绝任务。
 */
public class VirtualExecutorFactory implements ExecutorFactory {

    private static final Logger logger = LoggerFactory.getLogger(VirtualExecutorFactory.class);

    /** 虚拟执行器默认并发上限：未配置 {@code virtual-concurrency-limit} 时生效。 */
    public static final int DEFAULT_MAX_CONCURRENCY = 256;

    /** 托管线程池配置，按池名查并发上限；为 {@code null} 时全部用默认上限。 */
    private final ThreadingProperties properties;

    /** 显式指定的并发上限；非 {@code null} 时优先于配置，对本工厂建的每个池都生效。 */
    private final Integer maxConcurrency;

    /** 无配置构造：并发上限取 {@link #DEFAULT_MAX_CONCURRENCY}。 */
    public VirtualExecutorFactory() {
        this(null, null);
    }

    /**
     * 以托管线程池配置构造，建池时按池名查 {@code virtual-concurrency-limit}，
     * 转交平台线程工厂的类型也共用同一份配置。
     *
     * @param properties 托管线程池配置；可为 {@code null}，表示并发上限用默认值
     */
    public VirtualExecutorFactory(ThreadingProperties properties) {
        this(properties, null);
    }

    /**
     * 以显式并发上限构造，本工厂建的每个虚拟执行器都用该上限，不再查配置。
     *
     * @param maxConcurrency 同时执行任务体的最大并发数，必须为正数
     * @throws IllegalArgumentException 上限非正数时
     */
    public VirtualExecutorFactory(int maxConcurrency) {
        this(null, maxConcurrency);
    }

    private VirtualExecutorFactory(ThreadingProperties properties, Integer maxConcurrency) {
        if (maxConcurrency != null && maxConcurrency <= 0) {
            throw new IllegalArgumentException("虚拟执行器并发上限必须为正数: " + maxConcurrency);
        }
        this.properties = properties;
        this.maxConcurrency = maxConcurrency;
    }

    /**
     * 按类型分流建池：虚拟/默认/IO 密集/自定义建带并发上限的虚拟线程执行器；
     * CPU 密集/调度/优先级转交平台线程工厂按其档位建池。
     *
     * @param poolType 线程池类型
     * @param name 池名，用于虚拟线程命名与查并发上限配置（转交平台工厂时用于查配置与命名）
     * @return 新建的执行器，关闭由调用方负责
     */
    @Override
    public ExecutorService createExecutor(PoolType poolType, String name) {
        switch (poolType) {
            case VIRTUAL:
                return createVirtualExecutor(name);
            case DEFAULT:
                // 默认使用虚拟线程实现
                return createVirtualExecutor(name);
            case CPU_INTENSIVE:
                // CPU密集型任务仍然使用平台线程
                return new PlatformExecutorFactory(properties).createExecutor(poolType, name);
            case IO_INTENSIVE:
                // IO密集型任务非常适合虚拟线程
                return createVirtualExecutor(name);
            case SCHEDULED:
                // 调度任务仍然使用平台线程
                return new PlatformExecutorFactory(properties).createExecutor(poolType, name);
            case PRIORITY:
                // 优先级任务使用平台线程
                return new PlatformExecutorFactory(properties).createExecutor(poolType, name);
            case CUSTOM:
            default:
                return createVirtualExecutor(name);
        }
    }

    /**
     * 创建虚拟线程执行器
     *
     * @param name 线程池名称
     * @return 带信号量 bulkhead 的虚拟线程执行器
     */
    private ExecutorService createVirtualExecutor(String name) {
        // 使用官方推荐的API创建虚拟线程池
        ThreadFactory factory = Thread.ofVirtual().name("shiyu-" + name + "-virtual-", 0).factory();
        return new BoundedVirtualExecutorService(
                name, Executors.newThreadPerTaskExecutor(factory), resolveMaxConcurrency(name));
    }

    /**
     * 解析某池的并发上限：显式上限优先，其次命名池配置，再次默认池配置，
     * 都未配置（非正数）时用 {@link #DEFAULT_MAX_CONCURRENCY}。非正数不表示
     * 不限流——bulkhead 的目的就是给无界虚拟线程设界，需要更大并发请配大数值。
     */
    private int resolveMaxConcurrency(String name) {
        if (maxConcurrency != null) {
            return maxConcurrency;
        }
        if (properties != null) {
            ThreadingProperties.PoolProperties pool = properties.getPools().get(name);
            if (pool != null && pool.getVirtualConcurrencyLimit() > 0) {
                return pool.getVirtualConcurrencyLimit();
            }
            ThreadingProperties.PoolProperties defaultPool = properties.getDefaultPool();
            if (defaultPool != null && defaultPool.getVirtualConcurrencyLimit() > 0) {
                return defaultPool.getVirtualConcurrencyLimit();
            }
        }
        return DEFAULT_MAX_CONCURRENCY;
    }

    /**
     * 带信号量 bulkhead 的虚拟线程执行器：每任务仍是一虚拟线程，但任务体执行前
     * 先在该虚拟线程上获取许可，超限任务停车等待（不占载体线程），许可在任务
     * 结束（正常/异常）后归还。提交路径不阻塞、不拒绝，{@code submit}/
     * {@code invokeAll} 等经 {@link AbstractExecutorService} 统一走 {@link #execute}。
     *
     * <p>注意嵌套提交：任务持许可再向同一执行器提交子任务并同步等结果时，子任务
     * 也要许可；许可被这类父任务占满会互等。需要嵌套并行时请调大上限或用不同池。
     */
    private static class BoundedVirtualExecutorService extends AbstractExecutorService {

        /** 池名，日志中定位是哪个池的任务被中断放弃。 */
        private final String name;
        /** 每任务一虚拟线程的委托执行器。 */
        private final ExecutorService delegate;
        /** 公平信号量：许可按等待先后发放，避免后到任务长期抢先、早到任务饿死。 */
        private final Semaphore permits;

        BoundedVirtualExecutorService(String name, ExecutorService delegate, int maxConcurrency) {
            this.name = name;
            this.delegate = delegate;
            this.permits = new Semaphore(maxConcurrency, true);
        }

        /**
         * 把任务提交到虚拟线程执行器，任务体在许可内执行；执行器已关闭时由委托
         * 抛 {@link java.util.concurrent.RejectedExecutionException}，语义不变。
         *
         * @param command 要执行的任务
         */
        @Override
        public void execute(Runnable command) {
            Objects.requireNonNull(command, "command");
            delegate.execute(
                    () -> {
                        // 等许可前已被取消的 Future 不必再占许可排队。
                        if (command instanceof Future<?> future && future.isCancelled()) {
                            return;
                        }
                        try {
                            permits.acquire();
                        } catch (InterruptedException e) {
                            // 等许可时被中断（如 shutdownNow）：任务体未开始，恢复中断
                            // 标志后放弃执行。任务是 Future 时须把它置为取消，否则
                            // FutureTask.run() 永不被调用、get() 永久挂起。
                            Thread.currentThread().interrupt();
                            if (command instanceof Future<?> future) {
                                future.cancel(false);
                            }
                            logger.warn("虚拟执行器任务等并发许可时被中断，已放弃执行: pool={}", name);
                            return;
                        }
                        try {
                            command.run();
                        } finally {
                            permits.release();
                        }
                    });
        }

        /** 优雅关闭委托执行器：已提交任务（含等许可的）继续跑完。 */
        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        /**
         * 立即关闭委托执行器并中断正在执行的任务；等许可的任务被中断后放弃执行，
         * 其 Future 置为取消（见 {@link #execute}）。
         *
         * @return 未能开始执行的任务列表，语义同委托执行器
         */
        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        /** 判断执行器是否已关闭，透传委托状态。 */
        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        /** 判断执行器是否已完全终止，透传委托状态。 */
        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        /**
         * 等待委托执行器终止。
         *
         * @param timeout 最长等待时长
         * @param unit 时长单位
         * @return 超时前已终止为 {@code true}，超时仍未终止为 {@code false}
         * @throws InterruptedException 等待期间当前线程被中断时
         */
        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }

        /** 关闭执行器并等待终止，透传委托的 {@code close} 语义。 */
        @Override
        public void close() {
            delegate.close();
        }
    }
}
