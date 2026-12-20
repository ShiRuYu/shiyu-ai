package com.shiyu.ai.memory.implementation.domain.magma.adapter;
import com.shiyu.ai.memory.implementation.domain.magma.adapter.MagmaContextRetrievalAdapter;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.runtime.ContextQuery;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.memory.contract.api.MemoryQueryPort;
import com.shiyu.ai.memory.contract.model.*;

import org.junit.jupiter.api.Test;

import java.util.Map;

/**
 * 验证 MAGMA 上下文检索适配器：缺 subject 时 fail-closed、subject 转发到记忆查询。
 */
class MagmaContextRetrievalAdapterTest {
    @Test
    void missingSubjectFailsClosed() {
        MemoryQueryPort memory = mock(MemoryQueryPort.class);
        MagmaContextRetrievalAdapter adapter = new MagmaContextRetrievalAdapter(memory);

        assertTrue(
                adapter.retrieve(
                                new ContextQuery(
                                        new TenantId(1),
                                        new UserId(7),
                                        "magma",
                                        "progress",
                                        5,
                                        Map.of()))
                        .isEmpty());
        verifyNoInteractions(memory);
    }

    @Test
    void blankNamespaceReturnsEmptyWithoutCallingMemory() {
        MemoryQueryPort memory = mock(MemoryQueryPort.class);
        MagmaContextRetrievalAdapter adapter = new MagmaContextRetrievalAdapter(memory);

        for (String namespace : new String[] {null, "", "  "}) {
            assertTrue(
                    adapter.retrieve(
                                    new ContextQuery(
                                            new TenantId(1),
                                            new UserId(7),
                                            namespace,
                                            "progress",
                                            5,
                                            Map.of("subjectType", "USER", "subjectId", "7")))
                            .isEmpty());
        }
        verifyNoInteractions(memory);
    }

    @Test
    void subjectIsForwardedToMemoryQuery() {
        MemoryQueryPort memory = mock(MemoryQueryPort.class);
        when(memory.retrieve(any())).thenReturn(java.util.List.of());
        MagmaContextRetrievalAdapter adapter = new MagmaContextRetrievalAdapter(memory);

        adapter.retrieve(
                new ContextQuery(
                        new TenantId(1),
                        new UserId(7),
                        "magma",
                        "progress",
                        5,
                        Map.of("subjectType", "USER", "subjectId", "7")));

        verify(memory)
                .retrieve(
                        argThat(
                                query ->
                                        query.subjectType().equals("USER")
                                                && query.subjectId().equals("7")
                                                && query.tenantId().value() == 1
                                                && query.namespace().equals("magma")));
    }
}
