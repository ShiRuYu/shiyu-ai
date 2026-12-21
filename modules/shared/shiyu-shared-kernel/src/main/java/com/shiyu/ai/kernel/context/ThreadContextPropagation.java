package com.shiyu.ai.kernel.context;

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * 全部已注册 {@link ThreadContextPropagator} 的一次捕获：提交线程调用
 * {@link #capture()} 取得快照集合，工作线程调用 {@link #install()} 安装、
 * 任务结束后关闭作用域还原。任一传播器安装失败时已安装的按逆序还原，
 * 不留下半安装的上下文。
 *
 * <p>传播器经 ServiceLoader 在类加载时一次性发现；注册文件写错会直接抛错，
 * 而不是静默失去传播、让池线程串话问题悄悄回来。
 */
public final class ThreadContextPropagation {

    private static final List<ThreadContextPropagator> PROPAGATORS = loadPropagators();

    private final List<ThreadContextPropagator.Snapshot> snapshots;

    private ThreadContextPropagation(List<ThreadContextPropagator.Snapshot> snapshots) {
        this.snapshots = snapshots;
    }

    /** 在当前（提交）线程捕获全部已注册传播器的上下文快照。 */
    public static ThreadContextPropagation capture() {
        return capture(PROPAGATORS);
    }

    static ThreadContextPropagation capture(List<ThreadContextPropagator> propagators) {
        List<ThreadContextPropagator.Snapshot> snapshots = new ArrayList<>(propagators.size());
        for (ThreadContextPropagator propagator : propagators) {
            snapshots.add(propagator.capture());
        }
        return new ThreadContextPropagation(snapshots);
    }

    /**
     * 把捕获的快照安装到当前（工作）线程。
     *
     * @return 作用域，关闭时按逆序还原各传播器安装前的上下文
     */
    public ThreadContextPropagator.Scope install() {
        List<ThreadContextPropagator.Scope> installed = new ArrayList<>(snapshots.size());
        try {
            for (ThreadContextPropagator.Snapshot snapshot : snapshots) {
                installed.add(snapshot.install());
            }
        } catch (RuntimeException | Error failure) {
            closeAll(installed, failure);
            throw failure;
        }
        return () -> closeAll(installed, null);
    }

    private static void closeAll(List<ThreadContextPropagator.Scope> scopes, Throwable failure) {
        for (int index = scopes.size() - 1; index >= 0; index--) {
            try {
                scopes.get(index).close();
            } catch (RuntimeException | Error closeFailure) {
                if (failure != null) {
                    failure.addSuppressed(closeFailure);
                } else {
                    throw closeFailure;
                }
            }
        }
    }

    private static List<ThreadContextPropagator> loadPropagators() {
        List<ThreadContextPropagator> propagators = new ArrayList<>();
        ServiceLoader.load(ThreadContextPropagator.class).forEach(propagators::add);
        return List.copyOf(propagators);
    }
}
