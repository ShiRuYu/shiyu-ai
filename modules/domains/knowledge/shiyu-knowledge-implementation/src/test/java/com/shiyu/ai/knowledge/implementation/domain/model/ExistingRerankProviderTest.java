package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.knowledge.implementation.infrastructure.provider.adapter.ExistingRerankProvider;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证重排提供方对小候选集的确定性排序、合法唯一索引解析与 topK 截断，以及空响应和异常时回退原序。
 */
class ExistingRerankProviderTest {
    private final ChatEngine engine = mock(ChatEngine.class);
    private final ExistingRerankProvider provider = new ExistingRerankProvider(engine);

    @Test
    void returnsDeterministicOrderForSmallCandidateSets() {
        assertEquals("platform", provider.profile());
        assertEquals(List.of(), provider.rerank(new TenantId(1L), "q", null, 3));
        assertEquals(List.of(0), provider.rerank(new TenantId(1L), "q", List.of("one"), 3));
    }

    @Test
    void parsesValidUniqueIndexesAndClampsTopK() {
        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder().success(true).content("[2], 2, 9, bad, 0").build());
        assertEquals(List.of(2, 0), provider.rerank(new TenantId(1L), "q", List.of("a", "b", "c"), 99));
        verify(engine).chat(any());
    }

    @Test
    void fallsBackForEmptyResponseFailureAndProviderException() {
        when(engine.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content("bad").build());
        assertEquals(List.of(0), provider.rerank(new TenantId(1L), "q", List.of("a", "b"), 0));
        when(engine.chat(any()))
                .thenReturn(ChatResponse.builder().success(false).content("1").build());
        assertEquals(List.of(0, 1), provider.rerank(new TenantId(1L), "q", List.of("a", "b"), 2));
        when(engine.chat(any())).thenThrow(new IllegalStateException("down"));
        assertEquals(List.of(0), provider.rerank(new TenantId(1L), "q", List.of("a", "b"), 1));
        doReturn(null).when(engine).chat(any());
        assertEquals(List.of(0, 1), provider.rerank(new TenantId(1L), "q", List.of("a", "b"), 2));
        doReturn(ChatResponse.builder().success(true).content(null).build())
                .when(engine)
                .chat(any());
        assertEquals(List.of(0), provider.rerank(new TenantId(1L), "q", List.of("a", "b"), 1));
    }
}
