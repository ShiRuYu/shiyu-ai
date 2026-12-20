package com.shiyu.ai.common.thread.context;

import java.util.concurrent.Callable;

/**
 * 带身份快照的 {@link Callable}：构造时在当前（提交）线程捕获租户/用户快照，
 * {@link #call()} 时在执行线程安装该快照再跑委托任务，结束后还原执行线程原有身份，
 * 防止池化线程上身份串户。
 *
 * @param <T> 委托任务的返回值类型
 */
public class ContextAwareCallable<T> implements Callable<T> {

    /** 被包装的原始任务。 */
    private final Callable<T> delegate;
    /** 构造时捕获的提交线程身份快照。 */
    private final TaskContext contextSnapshot;

    /**
     * 包装委托任务，并立即捕获当前线程的身份快照——必须在提交线程构造，
     * 在工作线程构造只会捕获到工作线程的残留身份。
     *
     * @param delegate 原始任务
     */
    public ContextAwareCallable(Callable<T> delegate) {
        this.delegate = delegate;
        this.contextSnapshot = TaskContext.capture();
    }

    /**
     * 安装捕获的身份快照后执行委托任务，结束（无论成败）还原执行线程原有身份。
     *
     * @return 委托任务的返回值
     * @throws Exception 委托任务抛出的异常原样抛出
     */
    @Override
    public T call() throws Exception {
        return TaskContext.runWith(contextSnapshot, delegate);
    }
}
