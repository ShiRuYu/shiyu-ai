package com.shiyu.ai.knowledge.implementation.web.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeDocumentRelationService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 知识 Search And 关系 Controller Coverage 相关功能、边界条件、异常路径和协作行为。
 */
class KnowledgeSearchAndRelationControllerCoverageTest {
    private final KnowledgeIndexService index = mock(KnowledgeIndexService.class);
    private final KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
    private final KnowledgeDocumentRelationService relations =
            mock(KnowledgeDocumentRelationService.class);

    @BeforeEach
    void actor() {
        UserContext context = new UserContext();
        context.setUserId(8L);
        context.setCurrentTenantId(7L);
        context.setHomeTenantId(7L);
        UserContextHolder.setContext(context);
    }

    @AfterEach
    void clear() {
        UserContextHolder.clearContext();
    }

    @Test
    void mapsSearchDefaultsExplicitOptionsAndRebuild() {
        KnowledgeSearchController controller = new KnowledgeSearchController(index, spaces);
        when(index.hybridSearch(
                        any(ActorContext.class),
                        eq(3L),
                        anyString(),
                        any(RetrievalMode.class),
                        anyInt(),
                        anyDouble(),
                        anyBoolean()))
                .thenReturn(List.of());
        when(index.rebuild(eq(new TenantId(7L)), eq(3L))).thenReturn(101L);
        KnowledgeSearchController.SearchRequest defaults =
                new KnowledgeSearchController.SearchRequest(3L, "query", null, null, null, null);
        KnowledgeSearchController.SearchRequest explicit =
                new KnowledgeSearchController.SearchRequest(3L, "query", "vector", 10, 0.5, true);
        assertTrue(controller.search(defaults, "1").isSuccess());
        assertTrue(controller.search(explicit, "v1").isSuccess());
        // 前端历史别名 SEMANTIC 在 Web 入参处归一为 VECTOR，响应回显保持原值
        KnowledgeSearchController.SearchRequest semantic =
                new KnowledgeSearchController.SearchRequest(3L, "query", "SEMANTIC", 5, null, null);
        assertEquals("SEMANTIC", controller.search(semantic, "1").getData().mode());
        verify(index)
                .hybridSearch(
                        any(ActorContext.class),
                        eq(3L),
                        eq("query"),
                        eq(RetrievalMode.VECTOR),
                        eq(5),
                        anyDouble(),
                        anyBoolean());
        assertThrows(
                RuntimeException.class,
                () ->
                        controller.search(
                                new KnowledgeSearchController.SearchRequest(
                                        3L, "query", "INVALID", 5, null, null),
                                "1"));
        assertTrue(
                controller
                        .rebuild(new KnowledgeSearchController.RebuildRequest(3L), "1")
                        .isSuccess());
        verify(spaces, times(4))
                .requireAccess(anyLong(), eq(KnowledgeSpaceService.SpaceRole.VIEWER), any());
        verify(spaces).requireAccess(eq(3L), eq(KnowledgeSpaceService.SpaceRole.ADMIN), any());
    }

    @Test
    void mapsDocumentRelationsAndRejectsVersion() {
        KnowledgeDocumentRelationController controller =
                new KnowledgeDocumentRelationController(relations);
        when(relations.listDocuments(any(), eq(5L))).thenReturn(List.of());
        when(relations.listPointIds(any(), eq(11L))).thenReturn(List.of(5L));
        when(relations.listDocumentRelations(any(), eq(11L))).thenReturn(List.of());
        KnowledgeDocumentRelationController.ReplaceRequest docs =
                new KnowledgeDocumentRelationController.ReplaceRequest(List.of(11L), "RELATED");
        KnowledgeDocumentRelationController.ReplacePointsRequest points =
                new KnowledgeDocumentRelationController.ReplacePointsRequest(
                        List.of(5L), "RELATED");
        KnowledgeDocumentRelationController.ReplaceDocumentRelationsRequest all =
                new KnowledgeDocumentRelationController.ReplaceDocumentRelationsRequest(
                        List.of(
                                new KnowledgeDocumentRelationService.DocumentRelationRequest(
                                        12L, "RELATED")));
        assertTrue(controller.list(5L, "1").isSuccess());
        assertTrue(controller.replace(5L, docs, "1").isSuccess());
        assertEquals(List.of(5L), controller.listPoints(11L, "1").getData());
        assertTrue(controller.replacePoints(11L, points, "1").isSuccess());
        assertTrue(controller.listDocumentRelations(11L, "1").isSuccess());
        assertTrue(controller.replaceDocumentRelations(11L, all, "1").isSuccess());
        assertThrows(RuntimeException.class, () -> controller.list(5L, "2"));
    }
}
