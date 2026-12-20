package com.shiyu.ai.common.thread.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

/**
 * 验证强类型任务上下文：捕获、安装、还原与防泄漏语义。
 */
class TaskContextTest {

    @AfterEach
    void tearDown() {
        TaskContext.clear();
    }

    private static UserContext user(long userId, long tenantId) {
        UserContext user = new UserContext();
        user.setUserId(userId);
        user.setCurrentTenantId(tenantId);
        user.setHomeTenantId(tenantId);
        user.setUsername("user-" + userId);
        user.getExtInfo().put("k", "v");
        return user;
    }

    private static void bind(long tenantId, long userId) {
        TenantScope.set(new TenantId(tenantId));
        UserContextHolder.setContext(user(userId, tenantId));
    }

    @Test
    void captureAndInstallRoundTrip() {
        bind(7L, 42L);
        TaskContext snapshot = TaskContext.capture();

        TaskContext.clear();
        assertTrue(TenantScope.current().isEmpty());
        assertNull(UserContextHolder.getUserId());

        snapshot.install();
        assertEquals(7L, TenantScope.require().value());
        assertEquals(42L, UserContextHolder.getUserId());
        assertEquals("user-42", UserContextHolder.getContext().getUsername());
        assertEquals("v", UserContextHolder.getContext().getExtInfo().get("k"));

        // 读取返回的是拷贝：调用方改了它，快照本身不受影响
        UserContext read = snapshot.userContext();
        read.setUserId(99L);
        assertEquals(42L, snapshot.userContext().getUserId());
    }

    @Test
    void mdcSnapshotPropagatesAndRestores() {
        org.slf4j.MDC.put("traceId", "trace-abc");
        TaskContext snapshot = TaskContext.capture();
        org.slf4j.MDC.clear();

        TaskContext.runWith(
                snapshot,
                () -> assertEquals("trace-abc", org.slf4j.MDC.get("traceId")));
        assertNull(org.slf4j.MDC.get("traceId"));

        // 空快照安装清空工作线程残留 MDC，防池化线程串扰
        org.slf4j.MDC.put("traceId", "stale");
        new TaskContext(null, null).install();
        assertNull(org.slf4j.MDC.get("traceId"));
    }

    @Test
    void installEmptySnapshotClearsStaleIdentity() {
        bind(7L, 42L);
        TaskContext empty = new TaskContext(null, null);
        empty.install();
        assertTrue(TenantScope.current().isEmpty());
        assertNull(UserContextHolder.getUserId());
    }

    @Test
    void snapshotIsImmutableCopyOfSubmittingThread() {
        UserContext live = user(42L, 7L);
        TenantScope.set(new TenantId(7L));
        UserContextHolder.setContext(live);
        TaskContext snapshot = TaskContext.capture();

        // 提交线程事后改了自己的上下文，已捕获的快照不受影响
        live.setUserId(99L);
        live.getExtInfo().put("k", "changed");
        TenantScope.set(new TenantId(8L));

        assertEquals(7L, snapshot.tenantId().value());
        assertEquals(42L, snapshot.userContext().getUserId());
        assertEquals("v", snapshot.userContext().getExtInfo().get("k"));
    }

    @Test
    void runWithRestoresPreviousContext() throws Exception {
        bind(7L, 1L);
        TaskContext snapshotB = new TaskContext(new TenantId(8L), user(2L, 8L));

        AtomicLong seen = new AtomicLong();
        java.util.concurrent.Callable<Long> action =
                () -> {
                    seen.set(TenantScope.require().value());
                    return UserContextHolder.getUserId();
                };
        Long result = TaskContext.runWith(snapshotB, action);
        assertEquals(8L, seen.get());
        assertEquals(2L, result);
        // 执行完后恢复为 A
        assertEquals(7L, TenantScope.require().value());
        assertEquals(1L, UserContextHolder.getUserId());
    }

    @Test
    void runWithRestoresEmptyPreviousContext() {
        // 调用线程原本没有身份：任务用快照 B 跑完后，调用线程仍应没有身份
        TaskContext snapshotB = new TaskContext(new TenantId(8L), user(2L, 8L));
        TaskContext.runWith(snapshotB, () -> assertEquals(8L, TenantScope.require().value()));
        assertTrue(TenantScope.current().isEmpty());
        assertNull(UserContextHolder.getUserId());
    }

    @Test
    void runWithRestoresPreviousEvenWhenActionThrows() {
        bind(7L, 1L);
        TaskContext snapshotB = new TaskContext(new TenantId(8L), user(2L, 8L));
        java.util.concurrent.Callable<Void> action =
                () -> {
                    throw new IllegalStateException("boom");
                };
        assertThrows(IllegalStateException.class, () -> TaskContext.runWith(snapshotB, action));
        assertEquals(7L, TenantScope.require().value());
        assertEquals(1L, UserContextHolder.getUserId());
    }

    @Test
    void clearRemovesIdentity() {
        bind(7L, 42L);
        TaskContext.clear();
        assertTrue(TenantScope.current().isEmpty());
        assertNull(UserContextHolder.getUserId());
        assertNull(TaskContext.current().tenantId());
        assertNull(TaskContext.current().userContext());
    }
}
