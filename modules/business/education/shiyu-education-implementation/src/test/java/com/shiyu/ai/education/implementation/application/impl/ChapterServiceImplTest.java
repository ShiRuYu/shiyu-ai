package com.shiyu.ai.education.implementation.application.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.ChapterBO;
import com.shiyu.ai.education.implementation.domain.model.KnowledgeTextbookBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ChapterRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.KnowledgeTextbookRepository;
import com.shiyu.ai.education.implementation.web.dto.ChapterResponse;
import com.shiyu.ai.education.implementation.web.request.ChapterRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

/**
 * 验证 ChapterServiceImpl 按租户读写章节、完整树组装（孤儿与环）、仅叶子章节可更新删除、知识点链接去重去空替换。
 */
@SuppressWarnings("unchecked")
class ChapterServiceImplTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(9), new UserId(7), false);
    private final ChapterRepository chapters = mock(ChapterRepository.class);
    private final KnowledgeTextbookRepository links = mock(KnowledgeTextbookRepository.class);
    private final ChapterServiceImpl service = new ChapterServiceImpl(chapters, links);

    @Test
    void readsAndCreatesChaptersWithActorTenant() {
        ChapterBO chapter = new ChapterBO();
        chapter.setId(1L);
        when(chapters.selectById(ACTOR.tenantId(), 1L)).thenReturn(chapter);
        when(chapters.selectByTextbookId(ACTOR.tenantId(), 2L)).thenReturn(List.of(chapter));
        when(chapters.selectRootChapters(ACTOR.tenantId(), 2L)).thenReturn(List.of(chapter));
        when(chapters.selectByParentId(ACTOR.tenantId(), 3L)).thenReturn(List.of(chapter));
        ChapterRequest request = request();

        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            ChapterResponse response = mock(ChapterResponse.class);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ChapterBO.class), eq(ChapterResponse.class)))
                    .thenReturn(response);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(ChapterResponse.class)))
                    .thenReturn(List.of(response));
            assertEquals(response, service.getById(ACTOR, 1L));
            assertEquals(1, service.listByTextbookId(ACTOR, 2L).size());
            assertEquals(1, service.listRootChapters(ACTOR, 2L).size());
            assertEquals(1, service.listByParentId(ACTOR, 3L).size());
            assertEquals(response, service.create(ACTOR, request));
        }
        verify(chapters).insert(eq(ACTOR.tenantId()), any(ChapterBO.class));
    }

    @Test
    void updatesAndDeletesOnlyLeafChapters() {
        ChapterBO chapter = new ChapterBO();
        chapter.setId(1L);
        when(chapters.selectById(ACTOR.tenantId(), 1L))
                .thenReturn(chapter, chapter, chapter, null);
        when(chapters.selectByParentId(ACTOR.tenantId(), 1L))
                .thenReturn(List.of())
                .thenReturn(List.of(new ChapterBO()));
        service.update(ACTOR, 1L, request());
        verify(chapters).update(eq(ACTOR.tenantId()), eq(chapter));
        service.delete(ACTOR, 1L);
        verify(links).deleteByChapterId(ACTOR.tenantId(), 1L);
        assertThrows(ServiceException.class, () -> service.delete(ACTOR, 1L));
        assertThrows(ServiceException.class, () -> service.update(ACTOR, 1L, request()));
    }

    @Test
    void replacesKnowledgeLinksWithDistinctNonNullIds() {
        ChapterBO chapter = new ChapterBO();
        chapter.setTextbookId(2L);
        when(chapters.selectById(ACTOR.tenantId(), 1L)).thenReturn(chapter);
        KnowledgeTextbookBO first = new KnowledgeTextbookBO();
        first.setKnowledgeId(4L);
        KnowledgeTextbookBO duplicate = new KnowledgeTextbookBO();
        duplicate.setKnowledgeId(4L);
        KnowledgeTextbookBO missing = new KnowledgeTextbookBO();
        when(links.selectByChapterId(ACTOR.tenantId(), 1L))
                .thenReturn(List.of(first, duplicate, missing));
        assertEquals(List.of(4L), service.listKnowledgeIds(ACTOR, 1L));

        service.replaceKnowledgeIds(ACTOR, 1L, java.util.Arrays.asList(4L, null, 4L, 5L));
        verify(links).deleteByChapterId(ACTOR.tenantId(), 1L);
        verify(links, org.mockito.Mockito.times(2))
                .insert(eq(ACTOR.tenantId()), any(KnowledgeTextbookBO.class));
        service.replaceKnowledgeIds(ACTOR, 1L, null);
    }

    @Test
    void buildsFullTreeWithOrphansAndCycles() {
        ChapterBO rootLate = chapter(2L, 0L, 2);
        ChapterBO rootEarly = chapter(1L, 0L, 1);
        ChapterBO child = chapter(3L, 1L, 1);
        ChapterBO grandchild = chapter(4L, 3L, 1);
        ChapterBO orphan = chapter(5L, 999L, 3);
        ChapterBO cycleA = chapter(6L, 7L, 4);
        ChapterBO cycleB = chapter(7L, 6L, 5);
        when(chapters.selectByTextbookId(ACTOR.tenantId(), 2L))
                .thenReturn(
                        List.of(rootLate, child, grandchild, rootEarly, orphan, cycleA, cycleB));

        List<ChapterResponse> tree = service.getChapterTree(ACTOR, 2L);

        assertEquals(List.of(1L, 2L, 5L, 6L), tree.stream().map(ChapterResponse::id).toList());
        assertEquals(3L, tree.get(0).children().get(0).id());
        assertEquals(4L, tree.get(0).children().get(0).children().get(0).id());
        assertEquals(List.of(), tree.get(1).children());
        // 环上节点只出现一次：6 作根、7 作其子节点，不无限展开。
        assertEquals(List.of(7L), tree.get(3).children().stream().map(ChapterResponse::id).toList());
        assertEquals(List.of(), tree.get(3).children().get(0).children());
    }

    private static ChapterBO chapter(Long id, Long parentId, Integer order) {
        ChapterBO chapter = new ChapterBO();
        chapter.setId(id);
        chapter.setTextbookId(2L);
        chapter.setParentId(parentId);
        chapter.setName("chapter-" + id);
        chapter.setChapterOrder(order);
        return chapter;
    }

    private static ChapterRequest request() {
        ChapterRequest request = new ChapterRequest();
        request.setTextbookId(2L);
        request.setName("chapter");
        return request;
    }
}
