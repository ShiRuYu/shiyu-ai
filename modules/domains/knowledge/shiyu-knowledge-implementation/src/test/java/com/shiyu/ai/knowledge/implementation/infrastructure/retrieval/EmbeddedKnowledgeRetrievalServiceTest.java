package com.shiyu.ai.knowledge.implementation.infrastructure.retrieval;

import com.shiyu.ai.knowledge.implementation.infrastructure.retrieval.service.EmbeddedKnowledgeRetrievalService;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalHit;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalRequest;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalResult;
import com.shiyu.ai.knowledge.contract.model.KnowledgeSourceType;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeChunkBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeChunkRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeDocumentRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.service.KnowledgeIndexService;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

/**
 * 验证 Embedded 知识 Retrieval Service 相关功能、边界条件、异常路径和协作行为。
 */
class EmbeddedKnowledgeRetrievalServiceTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7L), new UserId(9L), false);

    @Test
    void validatesSecurityContextAndRetrievesDeduplicatedDocumentsAndEntries() {
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeIndexService index = mock(KnowledgeIndexService.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        KnowledgeSpaceService.SpaceView space =
                new KnowledgeSpaceService.SpaceView(
                        10L, "s", "d", "Space", "", "PUBLIC", "", "", null, "", "", "", 200, 20,
                        null, 1, null, null);
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(space));
        KnowledgeBO entry = new KnowledgeBO();
        entry.setId(42L);
        entry.setSpaceId(10L);
        entry.setName("Math");
        entry.setDescription("math entry");
        when(knowledge.searchBySpaceAndKeyword(ACTOR.tenantId(), 10L, "math", 10))
                .thenReturn(List.of(entry));
        KnowledgeChunkBO chunk = new KnowledgeChunkBO();
        chunk.setId(11L);
        chunk.setVersionId(12L);
        chunk.setMetadata("{\"knowledgeId\":42}");
        chunk.setPageNumber(3);
        chunk.setSectionPath("§1");
        when(chunks.getById(ACTOR.tenantId(), 11L)).thenReturn(chunk);
        KnowledgeDocumentBO document = new KnowledgeDocumentBO();
        document.setId(13L);
        document.setTitle("Math document");
        when(documents.selectById(ACTOR.tenantId(), 13L)).thenReturn(document);
        String longContent = "x".repeat(301);
        when(index.hybridSearch(
                        eq(ACTOR),
                        eq(10L),
                        eq("math"),
                        any(RetrievalMode.class),
                        anyInt(),
                        anyDouble(),
                        anyBoolean()))
                .thenReturn(
                        List.of(
                                new KnowledgeIndexService.HybridHit(
                                        11L, 13L, longContent, "math", 0.3, 0.4, 0.8, 0.0),
                                new KnowledgeIndexService.HybridHit(
                                        11L, 13L, "duplicate", "", 0.9, 0.1, 0.2, 0.0)));
        EmbeddedKnowledgeRetrievalService service =
                new EmbeddedKnowledgeRetrievalService(spaces, index, knowledge, chunks, documents);

        KnowledgeRetrievalResult missingContext = service.retrieve(null);
        assertFalse(missingContext.success());
        assertFalse(
                service.retrieve(
                                new KnowledgeRetrievalRequest(
                                        null, List.of(), Set.of(), null, "math", null, null, null,
                                        null))
                        .success());
        assertFalse(
                service.retrieve(
                                new KnowledgeRetrievalRequest(
                                        ACTOR, null, Set.of(), null, null, null, null, null, null))
                        .success());
        assertFalse(
                service.retrieve(
                                new KnowledgeRetrievalRequest(
                                        ACTOR, List.of(), Set.of(), null, "  ", null, null, null,
                                        null))
                        .success());

        KnowledgeRetrievalResult result =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(),
                                Set.of(),
                                RetrievalMode.HYBRID,
                                "math",
                                10,
                                5,
                                0D,
                                false));
        assertTrue(result.success());
        assertEquals(2, result.hits().size());
        assertEquals(2, result.citations().size());
        assertEquals(300, result.citations().get(1).excerpt().length());
        assertTrue(result.context().contains("[c1]"));
        verify(index)
                .hybridSearch(
                        eq(ACTOR), eq(10L), eq("math"), eq(RetrievalMode.HYBRID), eq(10), eq(0D), eq(false));
    }

    @Test
    void handlesSelectedSpacesEmptySourcesMissingChunkAndInvalidMetadata() {
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeIndexService index = mock(KnowledgeIndexService.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        KnowledgeSpaceService.SpaceView space =
                new KnowledgeSpaceService.SpaceView(
                        10L, "s", "d", "Space", "", "PUBLIC", "", "", null, "", "", "", 200, 20,
                        null, 1, null, null);
        KnowledgeSpaceService.SpaceView otherSpace =
                new KnowledgeSpaceService.SpaceView(
                        99L, "s99", "d", "Other", "", "PUBLIC", "", "", null, "", "", "", 200, 20,
                        null, 1, null, null);
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(space));
        doNothing()
                .when(spaces)
                .requireAccess(anyLong(), any(KnowledgeSpaceService.SpaceRole.class), eq(ACTOR));
        when(index.hybridSearch(
                        any(ActorContext.class),
                        anyLong(),
                        anyString(),
                        any(RetrievalMode.class),
                        anyInt(),
                        anyDouble(),
                        anyBoolean()))
                .thenReturn(
                        List.of(
                                new KnowledgeIndexService.HybridHit(
                                        99L, 13L, null, null, 0D, 0D, 0D, 0.4D)));
        when(chunks.getById(ACTOR.tenantId(), 99L)).thenReturn(null);
        KnowledgeBO entry = new KnowledgeBO();
        entry.setId(2L);
        entry.setSpaceId(10L);
        entry.setName("other");
        entry.setDescription(null);
        when(knowledge.searchBySpaceAndKeyword(ACTOR.tenantId(), 10L, "other", 1))
                .thenReturn(List.of(entry));
        EmbeddedKnowledgeRetrievalService service =
                new EmbeddedKnowledgeRetrievalService(spaces, index, knowledge, chunks, documents);

        assertThrows(
                ServiceException.class,
                () ->
                        service.retrieve(
                                new KnowledgeRetrievalRequest(
                                        ACTOR,
                                        List.of(99L),
                                        Set.of(KnowledgeSourceType.DOCUMENT),
                                        RetrievalMode.VECTOR,
                                        "q",
                                        1,
                                        1,
                                        0D,
                                        true)));
        verify(spaces).requireAccess(99L, KnowledgeSpaceService.SpaceRole.VIEWER, ACTOR);
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(otherSpace));
        KnowledgeRetrievalResult missingChunk =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(99L),
                                Set.of(KnowledgeSourceType.DOCUMENT),
                                RetrievalMode.VECTOR,
                                "q",
                                1,
                                1,
                                0D,
                                true));
        assertTrue(missingChunk.success());
        assertNull(missingChunk.hits().get(0).knowledgeId());
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of());
        assertTrue(
                service.retrieve(
                                new KnowledgeRetrievalRequest(
                                        ACTOR, List.of(), Set.of(), null, "q", 1, 1, null, null))
                        .hits()
                        .isEmpty());

        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(space));
        KnowledgeRetrievalResult entries =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(),
                                Set.of(KnowledgeSourceType.KNOWLEDGE_ENTRY),
                                null,
                                "other",
                                1,
                                0,
                                null,
                                null));
        assertTrue(entries.success());
        assertEquals(1, entries.hits().size());
        assertEquals("other", entries.hits().get(0).content());
    }

    @Test
    void mapsDocumentFallbacksAndRanksMixedSourcesForExplicitSpaces() {
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeIndexService index = mock(KnowledgeIndexService.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        KnowledgeSpaceService.SpaceView space =
                new KnowledgeSpaceService.SpaceView(
                        10L, "s", "d", "Space", "", "PUBLIC", "", "", null, "", "", "", 200, 20,
                        null, 1, null, null);
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(space));
        doNothing().when(spaces).requireAccess(10L, KnowledgeSpaceService.SpaceRole.VIEWER, ACTOR);
        KnowledgeBO entry = new KnowledgeBO();
        entry.setId(42L);
        entry.setSpaceId(10L);
        entry.setName("Math");
        entry.setDescription(null);
        when(knowledge.searchBySpaceAndKeyword(ACTOR.tenantId(), 10L, "math", 1000))
                .thenReturn(List.of(entry));
        when(index.hybridSearch(
                        eq(ACTOR),
                        eq(10L),
                        eq("math"),
                        any(RetrievalMode.class),
                        anyInt(),
                        anyDouble(),
                        anyBoolean()))
                .thenReturn(
                        List.of(
                                new KnowledgeIndexService.HybridHit(
                                        11L, 13L, null, null, 0.8D, 0.1D, 0D, 0.9D)));
        when(chunks.getById(ACTOR.tenantId(), 11L)).thenReturn(null);
        when(documents.selectById(ACTOR.tenantId(), 13L)).thenReturn(null);

        EmbeddedKnowledgeRetrievalService service =
                new EmbeddedKnowledgeRetrievalService(spaces, index, knowledge, chunks, documents);
        KnowledgeRetrievalResult result =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(10L, 10L),
                                Set.of(
                                        KnowledgeSourceType.DOCUMENT,
                                        KnowledgeSourceType.KNOWLEDGE_ENTRY),
                                RetrievalMode.KEYWORD,
                                "math",
                                0,
                                1000,
                                null,
                                null));

        assertTrue(result.success());
        assertEquals(2, result.hits().size());
        // 文档命中 rerank 0.9 高于知识点仅名称命中 0.7：弱知识点命中不再系统性排在前面。
        assertEquals("文档 13", result.hits().get(0).title());
        assertEquals("Math", result.hits().get(1).title());
        assertEquals("Math", result.hits().get(1).content());
        assertTrue(result.context().contains("[c1]"));
        verify(spaces, times(1)).requireAccess(10L, KnowledgeSpaceService.SpaceRole.VIEWER, ACTOR);
    }

    @Test
    void coversRetrievalScoringMetadataAndTextHelperEdges() throws Exception {
        EmbeddedKnowledgeRetrievalService service =
                new EmbeddedKnowledgeRetrievalService(
                        mock(KnowledgeSpaceService.class),
                        mock(KnowledgeIndexService.class),
                        mock(KnowledgeRepository.class),
                        mock(KnowledgeChunkRepository.class),
                        mock(KnowledgeDocumentRepository.class));
        Method knowledgeId =
                EmbeddedKnowledgeRetrievalService.class.getDeclaredMethod(
                        "knowledgeId", KnowledgeChunkBO.class);
        knowledgeId.setAccessible(true);
        KnowledgeChunkBO withoutMetadata = new KnowledgeChunkBO();
        assertNull(knowledgeId.invoke(service, new Object[] {null}));
        assertNull(knowledgeId.invoke(service, withoutMetadata));
        withoutMetadata.setMetadata("not-json");
        assertNull(knowledgeId.invoke(service, withoutMetadata));
        KnowledgeChunkBO overflowingMetadata = new KnowledgeChunkBO();
        overflowingMetadata.setMetadata("{\"knowledgeId\":\"999999999999999999999999999999\"}");
        assertNull(knowledgeId.invoke(service, overflowingMetadata));

        Method rank =
                EmbeddedKnowledgeRetrievalService.class.getDeclaredMethod(
                        "rankScore", KnowledgeRetrievalHit.class);
        rank.setAccessible(true);
        assertEquals(
                0.9D,
                rank.invoke(
                        service,
                        new KnowledgeRetrievalHit(
                                10L, 1L, null, null, null, "title", "content", null, null, null,
                                0.1D, 0.2D, 0.3D, 0.9D)));
        assertEquals(
                0.3D,
                rank.invoke(
                        service,
                        new KnowledgeRetrievalHit(
                                10L, 1L, null, null, null, "title", "content", null, null, null,
                                0.1D, 0.2D, 0.3D, 0D)));
        assertEquals(
                0.2D,
                rank.invoke(
                        service,
                        new KnowledgeRetrievalHit(
                                10L, 1L, null, null, null, "title", "content", null, null, null,
                                0.1D, 0.2D, 0D, 0D)));

        Method entryScore =
                EmbeddedKnowledgeRetrievalService.class.getDeclaredMethod(
                        "entryScore", KnowledgeBO.class, String.class);
        entryScore.setAccessible(true);
        KnowledgeBO bothMatch = new KnowledgeBO();
        bothMatch.setName("Math");
        bothMatch.setDescription("math entry");
        assertEquals(1.0D, (Double) entryScore.invoke(service, bothMatch, "math"), 1e-9);
        KnowledgeBO nameOnly = new KnowledgeBO();
        nameOnly.setName("Math");
        assertEquals(0.7D, (Double) entryScore.invoke(service, nameOnly, "math"), 1e-9);
        KnowledgeBO descOnly = new KnowledgeBO();
        descOnly.setDescription("math notes");
        assertEquals(0.3D, (Double) entryScore.invoke(service, descOnly, "math"), 1e-9);
        assertEquals(0.0D, (Double) entryScore.invoke(service, nameOnly, "bio"), 1e-9);
        assertEquals(0.0D, (Double) entryScore.invoke(service, new KnowledgeBO(), "math"), 1e-9);
        KnowledgeBO partial = new KnowledgeBO();
        partial.setName("Linear Geometry");
        assertEquals(
                0.35D, (Double) entryScore.invoke(service, partial, "linear algebra"), 1e-9);
    }

    @Test
    void filtersKnowledgeEntriesByNameOrDescriptionAndUsesFallbackDocumentTitle() {
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        KnowledgeSpaceService.SpaceView space =
                new KnowledgeSpaceService.SpaceView(
                        10L, "s", "d", "Space", "", "PUBLIC", "", "", null, "", "", "", 200, 20,
                        null, 1, null, null);
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(space));
        KnowledgeBO byDescription = new KnowledgeBO();
        byDescription.setId(1L);
        byDescription.setSpaceId(10L);
        byDescription.setName("unrelated");
        byDescription.setDescription("Physics reference");
        KnowledgeBO nullTitle = new KnowledgeBO();
        nullTitle.setId(3L);
        nullTitle.setSpaceId(10L);
        nullTitle.setName(null);
        nullTitle.setDescription("Physics notes");
        // 名称 / 描述过滤已下推到仓储层：桩只返回数据库会返回的命中行。
        when(knowledge.searchBySpaceAndKeyword(ACTOR.tenantId(), 10L, "physics", 10))
                .thenReturn(List.of(byDescription, nullTitle));
        KnowledgeDocumentBO untitled = new KnowledgeDocumentBO();
        untitled.setId(21L);
        untitled.setTitle(null);
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        KnowledgeIndexService index = mock(KnowledgeIndexService.class);
        when(index.hybridSearch(
                        any(ActorContext.class),
                        eq(10L),
                        eq("physics"),
                        any(RetrievalMode.class),
                        anyInt(),
                        anyDouble(),
                        anyBoolean()))
                .thenReturn(
                        List.of(
                                new KnowledgeIndexService.HybridHit(
                                        7L, 21L, "chunk", "", 0.5D, 0.1D, 0.2D, 0D)));
        KnowledgeChunkBO chunk = new KnowledgeChunkBO();
        chunk.setId(7L);
        chunk.setDocumentId(21L);
        when(chunks.getById(ACTOR.tenantId(), 7L)).thenReturn(chunk);
        when(documents.selectById(ACTOR.tenantId(), 21L)).thenReturn(untitled);
        EmbeddedKnowledgeRetrievalService service =
                new EmbeddedKnowledgeRetrievalService(spaces, index, knowledge, chunks, documents);

        KnowledgeRetrievalResult entries =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(),
                                Set.of(KnowledgeSourceType.KNOWLEDGE_ENTRY),
                                RetrievalMode.KEYWORD,
                                "physics",
                                10,
                                10,
                                0D,
                                false));
        assertEquals(2, entries.hits().size());
        assertEquals("Physics reference", entries.hits().getFirst().content());

        KnowledgeRetrievalResult documentResult =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(),
                                Set.of(KnowledgeSourceType.DOCUMENT),
                                RetrievalMode.KEYWORD,
                                "physics",
                                10,
                                10,
                                0D,
                                false));
        assertEquals("文档 21", documentResult.hits().getFirst().title());
    }

    @Test
    void knowledgeEntryScoresReflectMatchQualityAndDoNotOutrankStrongDocuments() {
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeIndexService index = mock(KnowledgeIndexService.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeChunkRepository chunks = mock(KnowledgeChunkRepository.class);
        KnowledgeDocumentRepository documents = mock(KnowledgeDocumentRepository.class);
        KnowledgeSpaceService.SpaceView space =
                new KnowledgeSpaceService.SpaceView(
                        10L, "s", "d", "Space", "", "PUBLIC", "", "", null, "", "", "", 200, 20,
                        null, 1, null, null);
        when(spaces.accessibleSpaces(ACTOR)).thenReturn(List.of(space));
        KnowledgeBO nameMatch = new KnowledgeBO();
        nameMatch.setId(1L);
        nameMatch.setSpaceId(10L);
        nameMatch.setName("Linear Algebra");
        KnowledgeBO descMatch = new KnowledgeBO();
        descMatch.setId(2L);
        descMatch.setSpaceId(10L);
        descMatch.setName("Geometry");
        descMatch.setDescription("linear algebra notes");
        when(knowledge.searchBySpaceAndKeyword(
                        ACTOR.tenantId(), 10L, "linear algebra", 10))
                .thenReturn(List.of(nameMatch, descMatch));
        when(index.hybridSearch(
                        any(ActorContext.class),
                        eq(10L),
                        eq("linear algebra"),
                        any(RetrievalMode.class),
                        anyInt(),
                        anyDouble(),
                        anyBoolean()))
                .thenReturn(
                        List.of(
                                new KnowledgeIndexService.HybridHit(
                                        7L, 21L, "chunk", "", 0.5D, 0.1D, 0.9D, 0D)));
        KnowledgeChunkBO chunk = new KnowledgeChunkBO();
        chunk.setId(7L);
        chunk.setDocumentId(21L);
        when(chunks.getById(ACTOR.tenantId(), 7L)).thenReturn(chunk);
        KnowledgeDocumentBO document = new KnowledgeDocumentBO();
        document.setId(21L);
        document.setTitle("Doc");
        when(documents.selectById(ACTOR.tenantId(), 21L)).thenReturn(document);
        EmbeddedKnowledgeRetrievalService service =
                new EmbeddedKnowledgeRetrievalService(spaces, index, knowledge, chunks, documents);

        KnowledgeRetrievalResult result =
                service.retrieve(
                        new KnowledgeRetrievalRequest(
                                ACTOR,
                                List.of(),
                                Set.of(
                                        KnowledgeSourceType.DOCUMENT,
                                        KnowledgeSourceType.KNOWLEDGE_ENTRY),
                                RetrievalMode.HYBRID,
                                "linear algebra",
                                10,
                                10,
                                0D,
                                false));

        assertTrue(result.success());
        assertEquals(3, result.hits().size());
        // 文档命中 rrf 0.9 排第一；名称全命中 0.7 第二；仅描述命中 0.3 第三。
        assertEquals("Doc", result.hits().get(0).title());
        assertEquals("Linear Algebra", result.hits().get(1).title());
        assertEquals("Geometry", result.hits().get(2).title());
        // 检索走数据库层过滤，不再全量拉取。
        verify(knowledge).searchBySpaceAndKeyword(ACTOR.tenantId(), 10L, "linear algebra", 10);
        verify(knowledge, never()).findBySpace(any(), any());
    }
}
