package com.shiyu.ai.common.thread.context;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 带身份传播的调度执行器包装：每次提交/调度时在提交线程捕获租户/用户/MDC
 * 快照（{@link TaskContext}），任务在调度池线程执行时安装、结束后还原。
 *
 * <p>不包装的调度池有两个问题：池线程若在请求线程上创建，旧的
 * InheritableThreadLocal 会把首个请求用户长期滞留、后续任务审计操作人串话；
 * 改为普通 ThreadLocal 后则完全拿不到提交者身份（如生成配额心跳落库无操作
 * 人）。周期任务在调度时捕获一次、每轮执行都安装同一快照并还原，空快照
 * 安装时清除残留身份。
 */
public class ContextPropagatingScheduledExecutorService implements ScheduledExecutorService {

    private final ScheduledExecutorService delegate;

    /**
     * 包装一个调度执行器，生命周期方法全部透传给被包装者。
     *
     * @param delegate 被包装的调度执行器
     */
    public ContextPropagatingScheduledExecutorService(ScheduledExecutorService delegate) {
        this.delegate = delegate;
    }

    private static Runnable wrap(Runnable task) {
        // 异常由 Future/调度池 afterExecute 记录，这里不重复打日志。
        return new ContextAwareRunnable(task, false);
    }

    private static <V> Callable<V> wrap(Callable<V> task) {
        TaskContext snapshot = TaskContext.capture();
        return () -> TaskContext.runWith(snapshot, task);
    }

    private static <V> List<Callable<V>> wrapAll(Collection<? extends Callable<V>> tasks) {
        return tasks.stream().map(task -> wrap(task)).toList();
    }

    @Override
    public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
        return delegate.schedule(wrap(command), delay, unit);
    }

    @Override
    public <V> ScheduledFuture<V> schedule(Callable<V> callable, long delay, TimeUnit unit) {
        return delegate.schedule(wrap(callable), delay, unit);
    }

    @Override
    public ScheduledFuture<?> scheduleAtFixedRate(
            Runnable command, long initialDelay, long period, TimeUnit unit) {
        return delegate.scheduleAtFixedRate(wrap(command), initialDelay, period, unit);
    }

    @Override
    public ScheduledFuture<?> scheduleWithFixedDelay(
            Runnable command, long initialDelay, long delay, TimeUnit unit) {
        return delegate.scheduleWithFixedDelay(wrap(command), initialDelay, delay, unit);
    }

    @Override
    public void execute(Runnable command) {
        delegate.execute(wrap(command));
    }

    @Override
    public Future<?> submit(Runnable task) {
        return delegate.submit(wrap(task));
    }

    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        return delegate.submit(wrap(task), result);
    }

    @Override
    public <T> Future<T> submit(Callable<T> task) {
        return delegate.submit(wrap(task));
    }

    @Override
    public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks)
            throws InterruptedException {
        return delegate.invokeAll(wrapAll(tasks));
    }

    @Override
    public <T> List<Future<T>> invokeAll(
            Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit)
            throws InterruptedException {
        return delegate.invokeAll(wrapAll(tasks), timeout, unit);
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks)
            throws InterruptedException, ExecutionException {
        return delegate.invokeAny(wrapAll(tasks));
    }

    @Override
    public <T> T invokeAny(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit)
            throws InterruptedException, ExecutionException, TimeoutException {
        return delegate.invokeAny(wrapAll(tasks), timeout, unit);
    }

    @Override
    public void shutdown() {
        delegate.shutdown();
    }

    @Override
    public List<Runnable> shutdownNow() {
        return delegate.shutdownNow();
    }

    @Override
    public boolean isShutdown() {
        return delegate.isShutdown();
    }

    @Override
    public boolean isTerminated() {
        return delegate.isTerminated();
    }

    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        return delegate.awaitTermination(timeout, unit);
    }

    @Override
    public void close() {
        delegate.close();
    }
}
