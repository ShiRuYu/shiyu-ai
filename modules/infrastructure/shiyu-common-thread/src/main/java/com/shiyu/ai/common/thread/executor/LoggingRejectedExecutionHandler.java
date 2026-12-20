package com.shiyu.ai.common.thread.executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 带饱和日志的拒绝策略包装：任务被拒绝时先记 warn（池名、策略、活跃线程、池大小、
 * 队列深度与剩余容量、已完成数、是否已关闭），再委托原策略处理（CallerRuns 在提交
 * 线程跑、Discard 丢弃、Abort 抛异常等语义不变）。池饱和不再无痕。
 */
public class LoggingRejectedExecutionHandler implements RejectedExecutionHandler {

    private static final Logger logger =
            LoggerFactory.getLogger(LoggingRejectedExecutionHandler.class);

    /** 线程池名称，日志中定位是哪个池饱和。 */
    private final String poolName;
    /** 原拒绝策略，日志后仍由它决定任务去向。 */
    private final RejectedExecutionHandler delegate;

    /**
     * 以池名与原策略创建包装。
     *
     * @param poolName 线程池名称
     * @param delegate 原拒绝策略，语义保持不变
     */
    public LoggingRejectedExecutionHandler(String poolName, RejectedExecutionHandler delegate) {
        this.poolName = poolName;
        this.delegate = delegate;
    }

    /**
     * 记录池饱和上下文后委托原策略处理被拒绝任务。
     *
     * @param task 被拒绝的任务
     * @param executor 拒绝任务的线程池
     */
    @Override
    public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
        logger.warn(
                "线程池拒绝任务: pool={}, policy={}, activeCount={}, poolSize={},"
                        + " maximumPoolSize={}, queueSize={}, queueRemainingCapacity={},"
                        + " completedTaskCount={}, shutdown={}",
                poolName,
                delegate.getClass().getSimpleName(),
                executor.getActiveCount(),
                executor.getPoolSize(),
                executor.getMaximumPoolSize(),
                executor.getQueue().size(),
                executor.getQueue().remainingCapacity(),
                executor.getCompletedTaskCount(),
                executor.isShutdown());
        delegate.rejectedExecution(task, executor);
    }
}
