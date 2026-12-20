package com.shiyu.ai.agent.implementation.runtime.service;
import com.shiyu.ai.agent.implementation.runtime.service.DefaultContextPolicy;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.agent.contract.runtime.*;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

/**
 * 验证 DefaultContextPolicy fail-closed 校验 accessScope：来源标签须与命名空间相符，
 * 参数化 scope 须与租户/用户/命名空间一致，未知或畸形 scope 拒绝，缺失输入不抛错。
 */
class DefaultContextPolicyTest {
    private final DefaultContextPolicy policy = new DefaultContextPolicy();
    private final ContextQuery query =
            new ContextQuery(
                    new com.shiyu.ai.kernel.context.TenantId(1L),
                    new com.shiyu.ai.kernel.context.UserId(2L),
                    "agent",
                    "question",
                    5,
                    null);

    private static ContextItem item(String accessScope) {
        return new ContextItem(
                "MEMORY", "m-1", "content", 0.9, null, List.of(), accessScope, Instant.now());
    }

    private static ContextQuery queryInNamespace(String namespace) {
        return new ContextQuery(
                new com.shiyu.ai.kernel.context.TenantId(1L),
                new com.shiyu.ai.kernel.context.UserId(2L),
                namespace,
                "question",
                5,
                null);
    }

    @Test
    void acceptsOnlyItemsWithAnExplicitNonBlankAccessScope() {
        assertTrue(policy.canRead(item("tenant:1:user:2"), query));
        assertFalse(policy.canRead(item(" "), query));
    }

    @Test
    void rejectsParameterizedScopesThatDoNotMatchTheQuery() {
        assertTrue(policy.canRead(item("tenant:1"), query));
        assertTrue(policy.canRead(item("tenant:1:namespace:agent"), query));
        assertFalse(policy.canRead(item("tenant:9"), query));
        assertFalse(policy.canRead(item("tenant:1:user:9"), query));
        assertFalse(policy.canRead(item("tenant:1:namespace:rag"), query));
        assertFalse(policy.canRead(item("user:2"), query));
    }

    @Test
    void rejectsUnknownOrMalformedScopes() {
        assertFalse(policy.canRead(item("public"), query));
        assertFalse(policy.canRead(item("tenant:abc"), query));
        assertFalse(policy.canRead(item("tenant:"), query));
        assertFalse(policy.canRead(item("tenant:1:tenant:1"), query));
        assertFalse(policy.canRead(item("tenant:1:role:admin"), query));
        assertFalse(policy.canRead(item("tenant:1:user"), query));
    }

    @Test
    void sourceLabelsMustMatchTheQueryNamespace() {
        assertTrue(policy.canRead(item("subject"), query));
        assertTrue(policy.canRead(item("knowledge-access"), queryInNamespace("rag")));
        assertTrue(policy.canRead(item("knowledge-access"), queryInNamespace(null)));
        assertFalse(policy.canRead(item("knowledge-access"), queryInNamespace("magma")));
        assertTrue(policy.canRead(item("tenant-subject"), queryInNamespace("magma")));
        assertFalse(policy.canRead(item("tenant-subject"), queryInNamespace("rag")));
    }

    @Test
    void rejectsMissingInputsWithoutThrowing() {
        assertFalse(policy.canRead(null, query));
        assertFalse(policy.canRead(item("tenant:1"), null));
        assertFalse(policy.canRead(null, null));
    }
}
