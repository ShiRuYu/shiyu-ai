package com.shiyu.ai.common.thread.api;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * 任务装饰器：在任务提交时（提交线程上）捕获上下文，包装出在工作线程执行时
 * 先恢复该上下文、执行后还原的任务，典型用途是透传租户/用户身份与链路追踪。
 *
 * <p>契约要点：{@link #decorate(Runnable)} 是唯一必须实现的方法，捕获动作必须发生在
 * 调用它的线程上而非任务真正运行时；{@code Callable}/{@code Supplier} 的默认实现
 * 都复用它，保证装饰真正作用于任务体。
 */
@FunctionalInterface
public interface TaskDecorator {

    /**
     * 装饰Runnable任务
     *
     * @param runnable 原始任务
     * @return 装饰后的任务
     */
    Runnable decorate(Runnable runnable);

    /**
     * 装饰Callable任务。
     *
     * <p>默认实现复用 {@link #decorate(Runnable)}：把真实任务包进被装饰的 Runnable 里执行，
     * 这样装饰（如上下文捕获/恢复、链路追踪）才真正作用于任务体。注意 {@code decorate(Runnable)}
     * 在调用本方法时就执行（装饰在提交线程上捕获上下文），被装饰的 Runnable 只在任务执行时才运行。
     *
     * @param callable 原始任务
     * @return 装饰后的任务
     */
    default <V> Callable<V> decorate(Callable<V> callable) {
        Objects.requireNonNull(callable, "callable is required");
        AtomicReference<V> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Runnable decorated =
                decorate(
                        () -> {
                            try {
                                result.set(callable.call());
                            } catch (Throwable t) {
                                failure.set(t);
                            }
                        });
        return () -> {
            decorated.run();
            Throwable t = failure.get();
            if (t instanceof Exception e) {
                throw e;
            }
            if (t instanceof Error err) {
                throw err;
            }
            if (t != null) {
                throw new RuntimeException(t);
            }
            return result.get();
        };
    }

    /**
     * 装饰Supplier任务。
     *
     * <p>默认实现复用 {@link #decorate(Runnable)}：把真实任务包进被装饰的 Runnable 里执行，
     * 这样装饰（如上下文捕获/恢复、链路追踪）才真正作用于任务体。
     *
     * @param supplier 原始任务
     * @return 装饰后的任务
     */
    default <T> Supplier<T> decorate(Supplier<T> supplier) {
        Objects.requireNonNull(supplier, "supplier is required");
        AtomicReference<T> result = new AtomicReference<>();
        Runnable decorated = decorate(() -> result.set(supplier.get()));
        return () -> {
            decorated.run();
            return result.get();
        };
    }
}
