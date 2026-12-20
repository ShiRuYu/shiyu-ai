package com.shiyu.ai.common.thread.otel;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * OpenTelemetry 任务装饰器：装饰时在提交线程捕获当前链路上下文，任务在工作线程
 * 执行时恢复该上下文并新建一个子 Span（{@code async-task}/{@code async-callable}/
 * {@code async-supplier}），任务结束即结束 Span，异常原样向外抛。
 */
@SuppressWarnings("try")
public class OtelTaskDecorator implements com.shiyu.ai.common.thread.api.TaskDecorator {

    /** 创建子 Span 用的 Tracer。 */
    private final Tracer tracer;

    /**
     * 创建OpenTelemetry任务装饰器
     *
     * @param tracer OpenTelemetry追踪器
     */
    public OtelTaskDecorator(Tracer tracer) {
        this.tracer = tracer;
    }

    /**
     * 在当前（提交）线程捕获链路上下文，包装出执行时恢复上下文并开
     * {@code async-task} 子 Span 的任务。
     *
     * @param runnable 原始任务
     * @return 带链路透传的任务
     */
    @Override
    public Runnable decorate(Runnable runnable) {
        // 获取当前OpenTelemetry上下文
        Context otelContext = Context.current();

        return () -> {
            // 在新线程中恢复OpenTelemetry上下文
            try (Scope scope = otelContext.makeCurrent()) {
                // 创建子Span
                Span span = tracer.spanBuilder("async-task").setParent(otelContext).startSpan();

                try (Scope spanScope = span.makeCurrent()) {
                    runnable.run();
                } finally {
                    span.end();
                }
            }
        };
    }

    /**
     * 在当前（提交）线程捕获链路上下文，包装出执行时恢复上下文并开
     * {@code async-callable} 子 Span 的任务。
     *
     * @param callable 原始任务
     * @return 带链路透传的任务，返回值与异常原样传递
     */
    @Override
    public <V> Callable<V> decorate(Callable<V> callable) {
        // 获取当前OpenTelemetry上下文
        Context otelContext = Context.current();

        return () -> {
            // 在新线程中恢复OpenTelemetry上下文
            try (Scope scope = otelContext.makeCurrent()) {
                // 创建子Span
                Span span = tracer.spanBuilder("async-callable").setParent(otelContext).startSpan();

                try (Scope spanScope = span.makeCurrent()) {
                    return callable.call();
                } finally {
                    span.end();
                }
            }
        };
    }

    /**
     * 在当前（提交）线程捕获链路上下文，包装出执行时恢复上下文并开
     * {@code async-supplier} 子 Span 的任务。
     *
     * @param supplier 原始任务
     * @return 带链路透传的任务，返回值原样传递
     */
    @Override
    public <T> Supplier<T> decorate(Supplier<T> supplier) {
        // 获取当前OpenTelemetry上下文
        Context otelContext = Context.current();

        return () -> {
            // 在新线程中恢复OpenTelemetry上下文
            try (Scope scope = otelContext.makeCurrent()) {
                // 创建子Span
                Span span = tracer.spanBuilder("async-supplier").setParent(otelContext).startSpan();

                try (Scope spanScope = span.makeCurrent()) {
                    return supplier.get();
                } finally {
                    span.end();
                }
            }
        };
    }
}
