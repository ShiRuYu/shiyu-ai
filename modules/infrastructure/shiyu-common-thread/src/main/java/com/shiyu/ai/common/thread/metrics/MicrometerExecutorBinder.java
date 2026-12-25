package com.shiyu.ai.common.thread.metrics;

import com.shiyu.ai.common.thread.executor.SafeExecutorService;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.binder.MeterBinder;

import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/**
 * 线程池指标绑定器：把一个执行器的运行状态注册为 Micrometer Gauge，
 * 指标名以 {@code executor.<池名>.} 为前缀。底层是 {@link ThreadPoolExecutor} 时
 * 暴露核心/最大/活跃线程数、队列大小与剩余容量、已完成任务数等细项；
 * 只是普通 {@link ExecutorService}（如虚拟线程执行器）时只暴露关闭/终止标记。
 *
 * <p>执行器经供应商懒解析：Gauge 每次被抓取时才调用供应商取当前执行器，
 * 绑定本身不取池、不建池。供应商返回 {@code null}（池尚未创建）时各 Gauge
 * 读数为 0，池被业务代码创建后自动读到真实值；池关闭后重建同名池时也跟随
 * 新池。绑定时执行器尚不存在、类型未知，则细项与关闭/终止标记一并注册，
 * 非线程池执行器（虚拟线程）的细项恒为 0。
 */
public class MicrometerExecutorBinder implements MeterBinder {

    /** 执行器供应商，每次抓取指标时调用；池未创建时返回 {@code null}。 */
    private final Supplier<ExecutorService> executorSupplier;
    /** 池名，拼进指标名前缀 {@code executor.<池名>.}。 */
    private final String name;

    /**
     * 创建指标绑定器（执行器已存在时用）。
     *
     * @param executor 线程池执行器，可能是安全包装，读取时先解包
     * @param name 线程池名称
     */
    public MicrometerExecutorBinder(ExecutorService executor, String name) {
        this(() -> executor, name);
    }

    /**
     * 创建指标绑定器（懒解析）：构造时不调用供应商，绑定时仅窥探一次、
     * 抓取指标时再解析；供应商不得因被调用而创建执行器（应只窥探已创建的池）。
     *
     * @param executorSupplier 执行器供应商，未创建时返回 {@code null}
     * @param name 线程池名称
     */
    public MicrometerExecutorBinder(Supplier<ExecutorService> executorSupplier, String name) {
        this.executorSupplier = Objects.requireNonNull(executorSupplier, "executorSupplier");
        this.name = name;
    }

    /**
     * 把执行器指标注册到注册表：绑定时仅窥探一次当前执行器以决定指标集
     * （已存在则按其实际类型注册细项或仅关闭/终止标记；尚不存在则两组都
     * 注册），Gauge 的值在每次抓取时经供应商重新解析。重复绑定同名指标由
     * 注册表去重，保留先注册的 Gauge。
     *
     * @param registry 指标注册表
     */
    @Override
    public void bindTo(MeterRegistry registry) {
        ExecutorService current = unwrap(executorSupplier.get());
        if (current instanceof ThreadPoolExecutor) {
            bindThreadPoolGauges(registry);
        } else if (current != null) {
            bindExecutorServiceGauges(registry);
        } else {
            bindThreadPoolGauges(registry);
            bindExecutorServiceGauges(registry);
        }
    }

    /** 解开安全包装取委托执行器；入参为 {@code null} 时返回 {@code null}。 */
    private static ExecutorService unwrap(ExecutorService executor) {
        return executor instanceof SafeExecutorService safe ? safe.getDelegate() : executor;
    }

    /**
     * 注册一个懒解析 Gauge。Micrometer 对 Gauge 的目标对象只持弱引用，
     * 故目标取供应商本身、且值函数显式捕获供应商，使其经注册表强可达，
     * 不会因绑定器被丢弃而被回收成 NaN。
     */
    private void gauge(
            MeterRegistry registry,
            String suffix,
            String description,
            ToDoubleFunction<ExecutorService> value) {
        Supplier<ExecutorService> supplier = executorSupplier;
        Gauge.builder(
                        "executor." + name + suffix,
                        supplier,
                        ignored -> {
                            ExecutorService executor = unwrap(supplier.get());
                            return executor == null ? 0d : value.applyAsDouble(executor);
                        })
                .description(description)
                .register(registry);
    }

    /** 注册线程池细项 Gauge；当前执行器不是 {@link ThreadPoolExecutor} 时读数为 0。 */
    private void bindThreadPoolGauges(MeterRegistry registry) {
        gauge(registry, ".core.pool.size", "线程池核心线程数",
                e -> e instanceof ThreadPoolExecutor pool ? pool.getCorePoolSize() : 0);
        gauge(registry, ".max.pool.size", "线程池最大线程数",
                e -> e instanceof ThreadPoolExecutor pool ? pool.getMaximumPoolSize() : 0);
        gauge(registry, ".active.count", "线程池活跃线程数",
                e -> e instanceof ThreadPoolExecutor pool ? pool.getActiveCount() : 0);
        gauge(registry, ".pool.size", "线程池当前线程数",
                e -> e instanceof ThreadPoolExecutor pool ? pool.getPoolSize() : 0);
        gauge(registry, ".queue.size", "线程池队列大小",
                e -> e instanceof ThreadPoolExecutor pool ? pool.getQueue().size() : 0);
        gauge(registry, ".queue.remaining.capacity", "线程池队列剩余容量",
                e -> e instanceof ThreadPoolExecutor pool
                        ? pool.getQueue().remainingCapacity()
                        : 0);
        gauge(registry, ".completed.task.count", "线程池已完成的任务数",
                e -> e instanceof ThreadPoolExecutor pool ? pool.getCompletedTaskCount() : 0);
        gauge(registry, ".task.count", "线程池总任务数",
                e -> e instanceof ThreadPoolExecutor pool
                        ? pool.getCompletedTaskCount() + pool.getActiveCount()
                        : 0);
    }

    /** 注册关闭/终止标记 Gauge。 */
    private void bindExecutorServiceGauges(MeterRegistry registry) {
        gauge(registry, ".terminated", "执行器是否已终止", e -> e.isTerminated() ? 1 : 0);
        gauge(registry, ".shutdown", "执行器是否已关闭", e -> e.isShutdown() ? 1 : 0);
    }

    /**
     * 创建任务执行计时器
     *
     * @param registry 指标注册表
     * @param name 计时器名称
     * @return 计时器
     */
    public static Timer createTaskTimer(MeterRegistry registry, String name) {
        return Timer.builder("executor.task.execution")
                .description("任务执行时间")
                .tag("name", name)
                .register(registry);
    }

    /**
     * 创建任务提交计时器
     *
     * @param registry 指标注册表
     * @param name 计时器名称
     * @return 计时器
     */
    public static Timer createSubmissionTimer(MeterRegistry registry, String name) {
        return Timer.builder("executor.task.submission")
                .description("任务提交时间")
                .tag("name", name)
                .register(registry);
    }

    /**
     * 包装执行器以收集指标
     *
     * @param executor 原始执行器
     * @param name 执行器名称
     * @param registry 指标注册表
     * @return 带指标收集的执行器
     */
    public static Executor wrapWithMetrics(
            ExecutorService executor, String name, MeterRegistry registry) {
        Timer taskTimer = createTaskTimer(registry, name);
        Timer submissionTimer = createSubmissionTimer(registry, name);

        return task -> {
            // 记录任务提交时间
            submissionTimer.record(
                    () -> {
                        // 执行任务并记录执行时间
                        taskTimer.record(() -> executor.execute(task));
                    });
        };
    }
}
