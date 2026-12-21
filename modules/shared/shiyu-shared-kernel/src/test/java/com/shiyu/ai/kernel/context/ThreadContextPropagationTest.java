package com.shiyu.ai.kernel.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 ThreadContextPropagation：捕获后安装可见提交值、关闭还原原值，
 * 某个传播器安装失败时已安装的按逆序还原、不留半安装上下文。
 */
class ThreadContextPropagationTest {

    private static final ThreadLocal<String> FIRST = new ThreadLocal<>();
    private static final ThreadLocal<String> SECOND = new ThreadLocal<>();

    @AfterEach
    void clear() {
        FIRST.remove();
        SECOND.remove();
    }

    private static ThreadContextPropagator propagator(ThreadLocal<String> holder) {
        return () -> {
            String snapshot = holder.get();
            return () -> {
                String previous = holder.get();
                if (snapshot == null) holder.remove();
                else holder.set(snapshot);
                return () -> {
                    if (previous == null) holder.remove();
                    else holder.set(previous);
                };
            };
        };
    }

    @Test
    void installsCapturedValuesAndRestoresPreviousOnClose() {
        FIRST.set("submitter-1");
        SECOND.set("submitter-2");
        ThreadContextPropagation propagation =
                ThreadContextPropagation.capture(List.of(propagator(FIRST), propagator(SECOND)));

        // 模拟池线程上的残留值。
        FIRST.set("residue-1");
        SECOND.remove();
        try (ThreadContextPropagator.Scope scope = propagation.install()) {
            assertEquals("submitter-1", FIRST.get());
            assertEquals("submitter-2", SECOND.get());
        }
        assertEquals("residue-1", FIRST.get());
        assertNull(SECOND.get());
    }

    @Test
    void emptySnapshotClearsResidue() {
        ThreadContextPropagation propagation =
                ThreadContextPropagation.capture(List.of(propagator(FIRST)));
        FIRST.set("residue");
        try (ThreadContextPropagator.Scope scope = propagation.install()) {
            assertNull(FIRST.get());
        }
        assertEquals("residue", FIRST.get());
    }

    @Test
    void installFailureRollsBackAlreadyInstalled() {
        FIRST.set("submitter");
        ThreadContextPropagator failing =
                () ->
                        () -> {
                            throw new IllegalStateException("install boom");
                        };
        ThreadContextPropagation propagation =
                ThreadContextPropagation.capture(List.of(propagator(FIRST), failing));

        FIRST.set("residue");
        assertThrows(IllegalStateException.class, propagation::install);
        assertEquals("residue", FIRST.get());
    }
}
