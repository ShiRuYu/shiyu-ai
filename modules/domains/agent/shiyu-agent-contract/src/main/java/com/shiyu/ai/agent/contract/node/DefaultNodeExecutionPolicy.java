package com.shiyu.ai.agent.contract.node;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.ThreadContextPropagation;
import com.shiyu.ai.kernel.context.ThreadContextPropagator;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * {@link NodeExecutionPolicy} 的唯一实现：重试循环与限时执行机制只此一份，
 * 节点与图执行共用。无状态，全部实例共享同一执行池；装配层以 Bean 注入，
 * 直构造的节点使用 {@link #shared()} 兜底，两条路径行为一致。
 */
public final class DefaultNodeExecutionPolicy implements NodeExecutionPolicy {

    /**
     * 超时执行共享池：全部节点与图执行共用，禁止每节点新建线程池。
     *
     * <p>节点执行以阻塞 IO 为主（LLM/RAG/工具调用，默认超时 30s），且 AgentCallNode
     * 会在池线程内同步嵌套执行子图、子节点再向同一池提交并阻塞等待（嵌套深度上限 5）；
     * 图执行本身也在池线程上运行并阻塞等节点。因此用 SynchronousQueue 让线程数随并发
     * 增长到上限 128，超限走 CallerRunsPolicy 由调用线程直接执行：不拒绝、不死锁，
     * 代价仅是饱和时该次执行失去超时强制。守护线程不阻塞 JVM 退出，池随 JVM 生命周期，
     * 不单独关闭。
     */
    private static final ExecutorService SHARED_EXECUTOR =
            new ThreadPoolExecutor(
                    16,
                    128,
                    60L,
                    TimeUnit.SECONDS,
                    new SynchronousQueue<>(),
                    new ThreadFactory() {
                        private final AtomicInteger sequence = new AtomicInteger();

                        @Override
                        public Thread newThread(Runnable runnable) {
                            Thread thread =
                                    new Thread(
                                            runnable,
                                            "agent-node-" + sequence.incrementAndGet());
                            thread.setDaemon(true);
                            return thread;
                        }
                    },
                    new ThreadPoolExecutor.CallerRunsPolicy());

    private static final DefaultNodeExecutionPolicy SHARED = new DefaultNodeExecutionPolicy();

    /** 共享单例：直构造节点与未注入场景的兜底，机制与池与注入实例完全一致。 */
    public static DefaultNodeExecutionPolicy shared() {
        return SHARED;
    }

    @Override
    public <T> T executeWithRetry(
            Callable<T> attempt,
            RetrySettings settings,
            Predicate<? super Exception> retryable,
            AttemptListener listener)
            throws Exception {
        int maxRetries = settings.maxRetries();
        long delayMs = settings.initialDelayMs();
        for (int attemptIndex = 0; attemptIndex <= maxRetries; attemptIndex++) {
            try {
                return attempt.call();
            } catch (Exception e) {
                if (!retryable.test(e)) {
                    throw e;
                }
                if (listener != null) {
                    listener.onFailure(attemptIndex, maxRetries, e);
                }
                if (attemptIndex >= maxRetries) {
                    throw e;
                }
                if (listener != null) {
                    listener.onRetry(attemptIndex + 1, maxRetries, delayMs);
                }
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException interrupted) {
                    // 恢复中断标记：sleep 已清除它，不恢复上层取消判定会误以为线程仍在正常运行。
                    Thread.currentThread().interrupt();
                    throw new RetryInterruptedException(interrupted);
                }
                delayMs = (long) (delayMs * settings.backoffMultiplier());
            }
        }
        throw new IllegalStateException("重试执行异常");
    }

    @Override
    public <T> T executeWithTimeout(
            Callable<T> task, long timeoutMs, Supplier<? extends Exception> timeoutFailure)
            throws Exception {
        if (timeoutMs <= 0) {
            return task.call();
        }
        TenantId tenantId = TenantScope.current().orElse(null);
        java.util.function.Consumer<NodeDeltaSink.Delta> deltaSink = NodeDeltaSink.current();
        // 登录用户等 ThreadLocal 上下文显式传播：存储已改为普通 ThreadLocal，
        // 池线程不会再继承创建它的请求用户；不传播则节点落库的审计操作人为空，
        // 不还原则用户（含 token）滞留在池线程串到后续其他租户任务。
        ThreadContextPropagation propagation = ThreadContextPropagation.capture();
        Future<T> future =
                SHARED_EXECUTOR.submit(
                        () -> {
                            TenantId previous = TenantScope.current().orElse(null);
                            if (tenantId == null) TenantScope.clear();
                            else TenantScope.set(tenantId);
                            java.util.function.Consumer<NodeDeltaSink.Delta> previousSink =
                                    NodeDeltaSink.bind(deltaSink);
                            ThreadContextPropagator.Scope scope = null;
                            try {
                                scope = propagation.install();
                                return task.call();
                            } finally {
                                if (scope != null) scope.close();
                                NodeDeltaSink.bind(previousSink);
                                if (previous == null) TenantScope.clear();
                                else TenantScope.set(previous);
                            }
                        });
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            // 解包抛根因：保留包装会让重试判定与终局日志看到 ExecutionException 而非真实类型；
            // 审批异常随之自然原样上抛，无需特判。
            if (e.getCause() instanceof Exception cause) throw cause;
            if (e.getCause() instanceof Error error) throw error;
            throw e;
        } catch (TimeoutException e) {
            future.cancel(true);
            throw timeoutFailure.get();
        } catch (InterruptedException e) {
            // 调用线程被取消/断开打断时，把打断传给执行线程；
            // 共享池不能 shutdownNow，靠 cancel(true) 传播，并恢复中断标记让上层快速退出。
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw e;
        }
    }
}
