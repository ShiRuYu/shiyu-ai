package com.shiyu.ai.agent.implementation.timeout;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.*;

/**
 * 实现 Timeout Policy Impl 相关的业务处理、协作逻辑或基础设施能力。
 */
@Slf4j
public class TimeoutPolicyImpl implements TimeoutPolicy {

    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(
                    Runtime.getRuntime().availableProcessors(),
                    r -> {
                        Thread t = new Thread(r, "agent-timeout-");
                        t.setDaemon(true);
                        return t;
                    });

    /**
     * 调用 Timeout Policy Impl 相关业务数据，并返回处理结果。
     *
     * @param callable 用于完成本次业务处理的 callable 参数。
     * @param config 用于完成本次业务处理的 config 参数。
     * @return 返回 Timeout Policy Impl 相关操作生成的结果数据。
     */
    @Override
    public <T> T executeWithTimeout(Callable<T> callable, TimeoutConfig config) throws Exception {
        return executeWithTimeoutMillis(callable, config.getNodeTimeoutMs(), "节点执行超时");
    }

    /**
     * 调用 Timeout Policy Impl 相关业务数据，并返回处理结果。
     *
     * @param callable 用于完成本次业务处理的 callable 参数。
     * @param config 用于完成本次业务处理的 config 参数。
     * @return 返回 Timeout Policy Impl 相关操作生成的结果数据。
     */
    @Override
    public <T> T executeWithGlobalTimeout(Callable<T> callable, TimeoutConfig config)
            throws Exception {
        return executeWithTimeoutMillis(callable, config.getGlobalTimeoutMs(), "全局执行超时");
    }

    /**
     * 在调度线程上执行调用并限时等待。超时时中断执行线程；等待线程被中断时同样取消
     * 执行中的任务后原样抛出中断异常（等待线程的中断标记由 {@code Future.get} 抛出
     * 中断异常时清除，无需再恢复），使取消信号能传到真正干活的线程。
     */
    private <T> T executeWithTimeoutMillis(Callable<T> callable, long timeoutMs, String label)
            throws Exception {
        Future<T> future = null;
        try {
            future = scheduler.submit(callable);
            return future.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            log.warn("{} ({}ms)", label, timeoutMs);
            if (future != null) {
                future.cancel(true);
            }
            throw new TimeoutException(label + ": " + timeoutMs + "ms");
        } catch (InterruptedException e) {
            if (future != null) {
                future.cancel(true);
            }
            throw e;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            throw new RuntimeException("节点执行异常", cause);
        }
    }

    /**
     * {@code close} 释放或移除当前操作涉及的资源。
     */
    @Override
    public void close() {
        scheduler.shutdownNow();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("Agent 超时调度线程池未能正常关闭");
            }
        } catch (InterruptedException exception) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
