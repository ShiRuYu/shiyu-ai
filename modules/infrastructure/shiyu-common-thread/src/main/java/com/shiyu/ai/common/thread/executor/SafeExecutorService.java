package com.shiyu.ai.common.thread.executor;

import com.shiyu.ai.common.thread.api.TaskDecorator;
import com.shiyu.ai.common.thread.context.ContextAwareRunnable;
import com.shiyu.ai.common.thread.context.ContextTaskDecorator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 执行器安全包装：委托真实执行器跑任务，提交前先经装饰链包装（透传身份等上下文），
 * 并自维护运行/已关闭/已终止状态——关闭后 {@code execute}/{@code submit} 直接抛
 * {@link IllegalStateException}，而不是等委托池抛拒绝异常。
 */
public class SafeExecutorService extends AbstractExecutorService {

    private static final Logger logger = LoggerFactory.getLogger(SafeExecutorService.class);

    /** 被包装的真实执行器，任务最终提交到这里。 */
    private final ExecutorService delegate;
    /** 任务装饰链，提交前在提交线程套用。 */
    private final TaskDecorator taskDecorator;
    private final AtomicReference<State> state = new AtomicReference<>(State.RUNNING);

    /** 自维护的生命周期状态，与委托池状态取或判断关闭/终止。 */
    private enum State {
        RUNNING,
        SHUTDOWN,
        TERMINATED
    }

    /**
     * 获取委托的执行器服务
     *
     * @return 委托的执行器服务
     */
    public ExecutorService getDelegate() {
        return delegate;
    }

    /**
     * 创建安全执行器服务
     *
     * @param delegate 委托的执行器服务
     */
    public SafeExecutorService(ExecutorService delegate) {
        this(delegate, new ContextTaskDecorator());
    }

    /**
     * 创建安全执行器服务
     *
     * @param delegate 委托的执行器服务
     * @param taskDecorator 任务装饰器
     */
    public SafeExecutorService(ExecutorService delegate, TaskDecorator taskDecorator) {
        this.delegate = delegate;
        this.taskDecorator = taskDecorator;
    }

    /**
     * 装饰后提交任务到委托池；已关闭时直接抛异常，不再尝试提交。
     *
     * @param command 要执行的任务
     * @throws IllegalStateException 本执行器已关闭时
     */
    @Override
    public void execute(Runnable command) {
        if (state.get() != State.RUNNING) {
            throw new IllegalStateException("执行器已关闭，无法执行新任务");
        }

        Runnable decoratedCommand = taskDecorator.decorate(command);
        delegate.execute(decoratedCommand);
    }

    /**
     * 优雅关闭：仅首次调用（运行→已关闭）时转发给委托池，重复调用无副作用；
     * 已提交任务继续跑完，新任务被拒。
     */
    @Override
    public void shutdown() {
        if (state.compareAndSet(State.RUNNING, State.SHUTDOWN)) {
            delegate.shutdown();
        }
    }

    /**
     * 立即关闭：中断正在执行的任务并返回队列中未执行的任务；已终止时直接返回空列表，
     * 不再转发给委托池。
     *
     * @return 未能开始执行的任务列表
     */
    @Override
    public List<Runnable> shutdownNow() {
        if (state.get() == State.TERMINATED) return List.of();
        state.set(State.SHUTDOWN);
        return delegate.shutdownNow();
    }

    /** 判断执行器是否已关闭。
     *
     * @return 本包装或委托池任一已关闭时为 {@code true}
     */
    @Override
    public boolean isShutdown() {
        return state.get() != State.RUNNING || delegate.isShutdown();
    }

    /** 判断执行器是否已完全终止。
     *
     * @return 本包装已确认终止或委托池已终止时为 {@code true}
     */
    @Override
    public boolean isTerminated() {
        return state.get() == State.TERMINATED || delegate.isTerminated();
    }

    /**
     * 等待委托池终止；确认终止后把本包装状态同步为已终止。
     *
     * @param timeout 最长等待时长
     * @param unit 时长单位
     * @return 超时前已终止为 {@code true}，超时仍未终止为 {@code false}
     * @throws InterruptedException 等待期间当前线程被中断时
     */
    @Override
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        boolean terminated = delegate.awaitTermination(timeout, unit);
        if (terminated) state.set(State.TERMINATED);
        return terminated;
    }

    /**
     * 为 {@code AbstractExecutorService} 的批量提交路径创建任务载体，
     * 内部再包一层身份上下文透传。
     *
     * @param runnable 原始任务
     * @param value 任务成功后 {@code Future.get()} 返回的预设结果
     * @param <T> 结果类型
     * @return 可提交执行的 FutureTask
     */
    @Override
    protected <T> RunnableFuture<T> newTaskFor(Runnable runnable, T value) {
        return new SafeFutureTask<>(runnable, value);
    }

    /**
     * 为 {@code AbstractExecutorService} 的批量提交路径创建任务载体，
     * 内部再包一层身份上下文透传。
     *
     * @param callable 原始任务
     * @param <T> 返回值类型
     * @return 可提交执行的 FutureTask
     */
    @Override
    protected <T> RunnableFuture<T> newTaskFor(Callable<T> callable) {
        return new SafeFutureTask<>(callable);
    }

    /**
     * 装饰后提交有返回值任务到委托池；已关闭时直接抛异常。
     *
     * @param task 要执行的任务
     * @param <T> 返回值类型
     * @return 可取结果/取消的 Future
     * @throws IllegalStateException 本执行器已关闭时
     */
    @Override
    public <T> Future<T> submit(Callable<T> task) {
        if (state.get() != State.RUNNING) {
            throw new IllegalStateException("执行器已关闭，无法提交新任务");
        }

        Callable<T> decoratedTask = taskDecorator.decorate(task);
        // 走 SafeFutureTask：提交方不取 Future 结果时，done() 兜底记根因日志。
        RunnableFuture<T> future = newTaskFor(decoratedTask);
        delegate.execute(future);
        return future;
    }

    /**
     * 装饰后提交任务到委托池；已关闭时直接抛异常。
     *
     * @param task 要执行的任务
     * @param result 任务成功后 {@code Future.get()} 返回的预设结果
     * @param <T> 结果类型
     * @return 可取结果/取消的 Future
     * @throws IllegalStateException 本执行器已关闭时
     */
    @Override
    public <T> Future<T> submit(Runnable task, T result) {
        if (state.get() != State.RUNNING) {
            throw new IllegalStateException("执行器已关闭，无法提交新任务");
        }

        RunnableFuture<T> future = newTaskFor(decorateForFuture(task), result);
        delegate.execute(future);
        return future;
    }

    /**
     * 装饰后提交任务到委托池；已关闭时直接抛异常。
     *
     * @param task 要执行的任务
     * @return 可等待完成/取消的 Future，成功时结果为 {@code null}
     * @throws IllegalStateException 本执行器已关闭时
     */
    @Override
    public Future<?> submit(Runnable task) {
        if (state.get() != State.RUNNING) {
            throw new IllegalStateException("执行器已关闭，无法提交新任务");
        }

        RunnableFuture<?> future = newTaskFor(decorateForFuture(task), null);
        delegate.execute(future);
        return future;
    }

    /**
     * 为 submit 路径装饰 Runnable：默认上下文装饰器改用不记日志的包装，异常由
     * SafeFutureTask.done() 统一兜底，避免同一堆栈打两遍；自定义装饰器原样套用。
     */
    private Runnable decorateForFuture(Runnable task) {
        if (taskDecorator instanceof ContextTaskDecorator) {
            return new ContextAwareRunnable(task, false);
        }
        return taskDecorator.decorate(task);
    }

    /**
     * 带身份透传与异常兜底日志的 FutureTask：任务体再包一层提交线程身份快照，
     * 完成时主动取结果，把无人接收的异常打到日志。
     *
     * @param <T> 结果类型
     */
    private static class SafeFutureTask<T> extends FutureTask<T> {

        /**
         * 包装 Runnable 任务并预设成功结果，构造时捕获提交线程身份快照。
         *
         * @param runnable 原始任务
         * @param result 任务成功后 {@code get()} 返回的预设结果
         */
        public SafeFutureTask(Runnable runnable, T result) {
            // 身份透传由 submit 的装饰或 invokeAll 的 execute 装饰完成，这里不再叠一层。
            super(runnable, result);
        }

        /**
         * 包装 Callable 任务，构造时捕获提交线程身份快照。
         *
         * @param callable 原始任务
         */
        public SafeFutureTask(Callable<T> callable) {
            super(callable);
        }

        /**
         * 任务结束（成功/失败/取消）后主动 {@code get()} 一次：异常在此记日志，
         * 避免提交方不取结果时失败无迹可查；被中断则恢复中断标记。
         */
        @Override
        protected void done() {
            try {
                get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                logger.warn("任务执行被中断", e);
            } catch (CancellationException e) {
                // 主动取消不是故障，不记 error。
                logger.debug("任务已取消");
            } catch (ExecutionException e) {
                // 解包到根因再记，提交方不取结果时失败也有完整堆栈；
                // Future 本身仍保留异常，调用方 get() 照常拿到 ExecutionException。
                Throwable root = e.getCause() == null ? e : e.getCause();
                while ((root instanceof ExecutionException
                                || root instanceof CompletionException)
                        && root.getCause() != null) {
                    root = root.getCause();
                }
                logger.error("任务执行异常", root);
            }
        }
    }
}
