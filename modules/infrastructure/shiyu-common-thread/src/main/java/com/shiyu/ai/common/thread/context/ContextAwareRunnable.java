package com.shiyu.ai.common.thread.context;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;

/**
 * 带身份快照的 {@link Runnable}：构造时在当前（提交）线程捕获租户/用户快照，
 * {@link #run()} 时在执行线程安装该快照再跑委托任务，结束后还原执行线程原有身份，
 * 防止池化线程上身份串户；任务异常先记日志再原样抛出。
 */
public class ContextAwareRunnable implements Runnable {

    private static final Logger logger = LoggerFactory.getLogger(ContextAwareRunnable.class);

    /** 被包装的原始任务。 */
    private final Runnable delegate;
    /** 构造时捕获的提交线程身份快照。 */
    private final TaskContext contextSnapshot;
    /** 是否在异常时记日志；Future 兜底日志已覆盖的路径传 false 避免重复堆栈。 */
    private final boolean logFailure;

    /**
     * 创建上下文感知的Runnable
     *
     * @param delegate 委托的Runnable任务
     */
    public ContextAwareRunnable(Runnable delegate) {
        this(delegate, true);
    }

    /**
     * 创建上下文感知的Runnable，可关闭异常日志（由外层 Future 兜底统一记录时用）。
     *
     * @param delegate 委托的Runnable任务
     * @param logFailure 异常时是否记日志
     */
    public ContextAwareRunnable(Runnable delegate, boolean logFailure) {
        this.delegate = delegate;
        this.contextSnapshot = TaskContext.capture();
        this.logFailure = logFailure;
    }

    /** 安装捕获的身份快照后执行委托任务；异常记日志后原样抛出，身份始终还原。 */
    @Override
    public void run() {
        try {
            TaskContext.runWith(contextSnapshot, delegate);
        } catch (Exception e) {
            if (logFailure) {
                logger.error("任务执行异常", e);
            }
            throw e;
        }
    }

    /**
     * 异步执行任务
     *
     * @param runnable 任务
     * @return CompletableFuture
     */
    public static CompletableFuture<Void> runAsync(Runnable runnable) {
        return CompletableFuture.runAsync(new ContextAwareRunnable(runnable));
    }

    /**
     * 异步执行有返回值的任务
     *
     * @param supplier 任务提供者
     * @param <T> 返回值类型
     * @return CompletableFuture
     */
    public static <T> CompletableFuture<T> supplyAsync(java.util.function.Supplier<T> supplier) {
        TaskContext contextSnapshot = TaskContext.capture();
        return CompletableFuture.supplyAsync(
                () -> TaskContext.runWith(contextSnapshot, supplier));
    }
}
