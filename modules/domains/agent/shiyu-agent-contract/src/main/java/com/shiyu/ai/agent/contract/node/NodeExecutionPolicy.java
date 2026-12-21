package com.shiyu.ai.agent.contract.node;

import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 节点与图执行的重试/超时横切端口：全域只保留这一套机制，节点级执行（BaseNode）
 * 与执行级调用（AgentExecutor 的全局超时、图级重试）共用同一组件，
 * 避免两套实现语义漂移。机制语义以节点现行行为为准，调用方差异
 * （重试参数、不可重试异常、日志、超时异常形态）经参数传入，不复制机制。
 */
public interface NodeExecutionPolicy {

    /**
     * 重试参数：最多重试 {@code maxRetries} 次（总尝试次数为 maxRetries+1），
     * 首次重试前等待 {@code initialDelayMs}，之后每次等待乘以 {@code backoffMultiplier}；
     * 乘数取 1 即固定间隔。
     */
    record RetrySettings(int maxRetries, long initialDelayMs, double backoffMultiplier) {

        /** 固定间隔重试：每次重试前等待相同毫秒数。 */
        public static RetrySettings fixedInterval(int maxRetries, long intervalMs) {
            return new RetrySettings(maxRetries, intervalMs, 1.0);
        }
    }

    /** 重试过程回调：调用方借此记录失败与重试日志，机制本身不写业务日志。 */
    interface AttemptListener {

        /** 一次尝试失败且异常可重试时回调（含最后一次尝试）；不可重试异常不回调。 */
        default void onFailure(int attempt, int maxRetries, Exception error) {
        }

        /** 进入下一次尝试前回调，{@code delayMs} 为本次实际等待毫秒数。 */
        default void onRetry(int attempt, int maxRetries, long delayMs) {
        }
    }

    /** 重试等待被中断：与尝试本身抛出的 InterruptedException 区分，调用方据此走中断退出而非失败兜底。 */
    class RetryInterruptedException extends InterruptedException {

        public RetryInterruptedException() {
            super("重试等待被中断");
        }

        /** 以原始中断异常为 cause 创建，保留中断来源链。 */
        public RetryInterruptedException(Throwable cause) {
            super("重试等待被中断");
            initCause(cause);
        }
    }

    /**
     * 按设置重试执行一次尝试：异常经 {@code retryable} 判定为不可重试时立即原样抛出；
     * 可重试异常在尝试耗尽后原样抛出最后一次的异常，由调用方决定兜底或上抛。
     * 重试等待被中断时抛 {@link RetryInterruptedException}。
     *
     * @param attempt 单次尝试，含其内部的超时与成功后处理
     * @param settings 重试次数与退避参数
     * @param retryable 异常是否可重试的判定
     * @param listener 失败/重试回调，可为空
     * @return 首次成功尝试的结果
     */
    <T> T executeWithRetry(
            Callable<T> attempt,
            RetrySettings settings,
            Predicate<? super Exception> retryable,
            AttemptListener listener)
            throws Exception;

    /**
     * 限时执行一次调用：{@code timeoutMs} 不大于 0 时在调用线程直接执行、不设超时；
     * 否则在共享执行池上运行并限时等待，调用方的租户与登录用户上下文显式传播到
     * 执行线程、任务结束后还原，池线程不滞留身份。
     * 超时取消执行任务并抛 {@code timeoutFailure} 给出的异常；等待线程被中断时
     * 同样取消任务、恢复中断标记后原样抛出中断异常。任务异常解包
     * ExecutionException 后抛根因（Exception 原样、Error 原样），
     * 人工审批异常亦随之原样上抛。
     *
     * @param task 要限时执行的调用
     * @param timeoutMs 超时毫秒数，不大于 0 表示不限时
     * @param timeoutFailure 超时时抛出的异常构造器，形态由调用方决定
     * @return 调用结果
     */
    <T> T executeWithTimeout(
            Callable<T> task, long timeoutMs, Supplier<? extends Exception> timeoutFailure)
            throws Exception;
}
