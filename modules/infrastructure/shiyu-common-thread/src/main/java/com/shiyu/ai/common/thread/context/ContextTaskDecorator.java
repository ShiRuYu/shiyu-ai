package com.shiyu.ai.common.thread.context;

import com.shiyu.ai.common.thread.api.TaskDecorator;

import java.util.concurrent.Callable;

/**
 * 身份上下文装饰器：装饰时在提交线程捕获租户/用户快照，任务在工作线程执行时
 * 安装该快照、结束后还原，是托管线程池装饰链中始终存在的一层。
 */
public class ContextTaskDecorator implements TaskDecorator {

    /**
     * 在当前（提交）线程捕获身份快照，包成 {@link ContextAwareRunnable}。
     *
     * @param runnable 原始任务
     * @return 执行时先安装提交线程身份、结束后还原的任务
     */
    @Override
    public Runnable decorate(Runnable runnable) {
        return new ContextAwareRunnable(runnable);
    }

    /**
     * 在当前（提交）线程捕获身份快照，任务执行时安装、结束后还原。
     *
     * @param callable 原始任务
     * @return 带身份透传的任务，返回值与异常均原样传递
     */
    @Override
    public <V> Callable<V> decorate(Callable<V> callable) {
        TaskContext snapshot = TaskContext.capture();
        return () -> TaskContext.runWith(snapshot, callable);
    }
}
