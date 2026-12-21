package com.shiyu.ai.common.foundation.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.ThreadContextPropagation;
import com.shiyu.ai.kernel.context.ThreadContextPropagator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证用户上下文不再被子线程隐式继承（池线程不滞留首个请求用户），且经
 * UserContextPropagator 显式传播时安装拷贝、结束后还原/清除、空快照清残留。
 */
class UserContextPropagatorTest {

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
    }

    private static UserContext user(long userId, String username) {
        UserContext user = new UserContext();
        user.setUserId(userId);
        user.setUsername(username);
        user.setToken("token-" + userId);
        user.getExtInfo().put("k", "v" + userId);
        return user;
    }

    @Test
    void childThreadDoesNotInheritUserContext() throws Exception {
        UserContextHolder.setContext(user(1L, "alice"));
        AtomicReference<Long> childUserId = new AtomicReference<>(-1L);
        Thread child = new Thread(() -> childUserId.set(UserContextHolder.getUserId()));
        child.start();
        child.join(5_000);
        assertNull(childUserId.get());
    }

    @Test
    void propagatorInstallsCopyAndRestoresPrevious() {
        UserContext submitter = user(1L, "alice");
        UserContextHolder.setContext(submitter);
        ThreadContextPropagator.Snapshot snapshot = new UserContextPropagator().capture();

        // 提交线程事后修改不影响已捕获快照。
        submitter.setUsername("alice-changed");
        submitter.getExtInfo().put("k", "changed");

        // 模拟池线程残留的另一个用户。
        UserContextHolder.setContext(user(2L, "bob"));
        try (ThreadContextPropagator.Scope scope = snapshot.install()) {
            assertEquals(1L, UserContextHolder.getUserId());
            assertEquals("alice", UserContextHolder.getUsername());
            assertEquals("v1", UserContextHolder.getContext().getExtInfo().get("k"));
            // 工作线程修改不污染快照，再次安装仍是原值。
            UserContextHolder.getContext().setUsername("mutated");
        }
        assertEquals(2L, UserContextHolder.getUserId());

        try (ThreadContextPropagator.Scope scope = snapshot.install()) {
            assertEquals("alice", UserContextHolder.getUsername());
        }
        assertEquals(2L, UserContextHolder.getUserId());
    }

    @Test
    void emptySnapshotClearsResidueAndRestoresItAfterwards() {
        UserContextHolder.clearContext();
        ThreadContextPropagator.Snapshot snapshot = new UserContextPropagator().capture();

        UserContextHolder.setContext(user(2L, "bob"));
        try (ThreadContextPropagator.Scope scope = snapshot.install()) {
            assertNull(UserContextHolder.getContext());
        }
        assertEquals(2L, UserContextHolder.getUserId());
    }

    @Test
    void propagatorIsRegisteredForServiceLoaderDiscovery() {
        boolean found =
                ServiceLoader.load(ThreadContextPropagator.class).stream()
                        .anyMatch(provider -> provider.type() == UserContextPropagator.class);
        assertTrue(found, "UserContextPropagator 应经 META-INF/services 注册");

        // 统一捕获入口能拿到用户上下文（节点池走的就是这条路径）。
        UserContextHolder.setContext(user(3L, "carol"));
        ThreadContextPropagation propagation = ThreadContextPropagation.capture();
        UserContextHolder.setContext(user(4L, "dave"));
        try (ThreadContextPropagator.Scope scope = propagation.install()) {
            assertEquals(3L, UserContextHolder.getUserId());
        }
        assertEquals(4L, UserContextHolder.getUserId());
    }
}
