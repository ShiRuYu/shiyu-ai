package com.shiyu.ai.common.thread.context;

import com.shiyu.ai.common.thread.api.TaskDecorator;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * 组合装饰器：把多个 {@link TaskDecorator} 串成一条链。列表顺序即由外到内——
 * 第一个装饰器最先在提交线程捕获、最外层包裹任务，执行时也最先恢复其上下文。
 */
public class CompositeTaskDecorator implements TaskDecorator {

    /** 装饰链，由外到内排列；构造时复制为不可变列表。 */
    private final List<TaskDecorator> decorators;

    /**
     * 以给定装饰链构造组合装饰器，列表顺序即由外到内。
     *
     * @param decorators 装饰链，由外到内排列；内部复制一份，后续改动入参列表不影响本实例
     */
    public CompositeTaskDecorator(List<TaskDecorator> decorators) {
        this.decorators = List.copyOf(decorators);
    }

    /**
     * 从链尾向链头逐层包裹任务，使链头装饰器位于最外层。
     *
     * @param runnable 原始任务
     * @return 套上整条装饰链的任务；链为空时原样返回
     */
    @Override
    public Runnable decorate(Runnable runnable) {
        Runnable decorated = runnable;
        for (int index = decorators.size() - 1; index >= 0; index--) {
            decorated = decorators.get(index).decorate(decorated);
        }
        return decorated;
    }

    /**
     * 从链尾向链头逐层包裹任务，使链头装饰器位于最外层。
     *
     * @param callable 原始任务
     * @return 套上整条装饰链的任务；链为空时原样返回
     */
    @Override
    public <V> Callable<V> decorate(Callable<V> callable) {
        Callable<V> decorated = callable;
        for (int index = decorators.size() - 1; index >= 0; index--) {
            decorated = decorators.get(index).decorate(decorated);
        }
        return decorated;
    }
}
