package com.shiyu.ai.agent.implementation.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.shiyu.ai.agent.contract.node.DefaultNodeExecutionPolicy;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeoutException;

/**
 * 验证节点池任务能看到提交者的登录用户（审计操作人不再为空、也不串成池线程
 * 创建者的用户）：executeWithTimeout 显式传播用户上下文，嵌套执行同样可见，
 * 无用户提交时任务内用户为空，提交线程自身上下文不受影响。
 */
class NodeExecutionUserContextPropagationTest {

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
        TenantScope.clear();
    }

    private static UserContext user(long userId, String username) {
        UserContext user = new UserContext();
        user.setUserId(userId);
        user.setUsername(username);
        return user;
    }

    @Test
    void nodeTaskSeesSubmitterUserAndTenant() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        TenantScope.set(new TenantId(7L));
        UserContextHolder.setContext(user(1L, "alice"));

        String seen =
                policy.executeWithTimeout(
                        () ->
                                UserContextHolder.getUsername()
                                        + "@"
                                        + TenantScope.require().value(),
                        5_000,
                        () -> new TimeoutException("timeout"));
        assertEquals("alice@7", seen);
        // 提交线程上下文不被池任务改动。
        assertEquals("alice", UserContextHolder.getUsername());
    }

    @Test
    void nestedNodeTaskStillSeesUser() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        UserContextHolder.setContext(user(2L, "bob"));

        String seen =
                policy.executeWithTimeout(
                        () ->
                                policy.executeWithTimeout(
                                        UserContextHolder::getUsername,
                                        5_000,
                                        () -> new TimeoutException("timeout")),
                        5_000,
                        () -> new TimeoutException("timeout"));
        assertEquals("bob", seen);
    }

    @Test
    void nodeTaskWithoutSubmitterUserSeesNoUser() throws Exception {
        NodeExecutionPolicy policy = DefaultNodeExecutionPolicy.shared();
        // 先以有用户身份跑一个任务，再无用户提交：后者不能看到前者残留。
        UserContextHolder.setContext(user(3L, "carol"));
        assertEquals(
                "carol",
                policy.executeWithTimeout(
                        UserContextHolder::getUsername,
                        5_000,
                        () -> new TimeoutException("timeout")));

        UserContextHolder.clearContext();
        assertNull(
                policy.executeWithTimeout(
                        UserContextHolder::getUsername,
                        5_000,
                        () -> new TimeoutException("timeout")));
    }
}
