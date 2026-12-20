package com.shiyu.ai.knowledge.implementation.application.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.application.service.graph.KnowledgeGraph;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeRelationBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 覆盖知识点关系的方向查询、环拒绝、权重与前置关系、图边同步，以及目标缺失或已删时的视图过滤。
 */
class KnowledgeRelationServiceImplTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(11), new UserId(12), false);

    @Test
    void listsDirectionalRelationsAndFiltersMissingTargets() {
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeGraph graph = mock(KnowledgeGraph.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeBO source = knowledge(1L, 7L, "source");
        KnowledgeBO target = knowledge(2L, 7L, "target");
        KnowledgeRelationBO pre = relation(1L, 2L, RelationType.PRE);
        when(knowledge.findById(ACTOR.tenantId(), 1L)).thenReturn(source);
        when(knowledge.findById(ACTOR.tenantId(), 2L)).thenReturn(target);
        when(knowledge.findById(ACTOR.tenantId(), 9L)).thenReturn(null);
        when(relations.findBySourceId(ACTOR.tenantId(), 7L, 1L)).thenReturn(List.of(pre));
        when(relations.findByTargetId(ACTOR.tenantId(), 7L, 1L)).thenReturn(List.of(pre));
        when(relations.findBySourceIdAndType(ACTOR.tenantId(), 7L, 1L, RelationType.PRE))
                .thenReturn(List.of(pre));
        when(relations.findByTargetIdAndType(ACTOR.tenantId(), 7L, 1L, RelationType.PRE))
                .thenReturn(List.of(relation(9L, 1L, RelationType.PRE)));
        when(relations.findBySourceIdAndType(ACTOR.tenantId(), 7L, 1L, RelationType.RELATED))
                .thenReturn(List.of(relation(1L, 2L, RelationType.RELATED)));
        KnowledgeRelationServiceImpl service =
                new KnowledgeRelationServiceImpl(relations, knowledge, graph, spaces);
        assertEquals(1, service.list(ACTOR, 1L).size());
        assertEquals(1, service.getPrerequisites(ACTOR, 1L).size());
        assertTrue(service.getSubsequent(ACTOR, 1L).isEmpty());
        assertEquals(1, service.getRelated(ACTOR, 1L).size());
        verify(spaces, atLeast(4))
                .requireAccess(eq(7L), eq(KnowledgeSpaceService.SpaceRole.VIEWER), eq(ACTOR));
    }

    @Test
    void addsRejectsCyclesAndRemovesRelationsWithGraphEdges() {
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeGraph graph = mock(KnowledgeGraph.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        KnowledgeBO source = knowledge(1L, 7L, "source");
        KnowledgeBO target = knowledge(2L, 7L, "target");
        when(knowledge.findById(ACTOR.tenantId(), 1L)).thenReturn(source);
        when(knowledge.findById(ACTOR.tenantId(), 2L)).thenReturn(target);
        when(relations.exists(any(), anyLong(), anyLong(), anyLong(), any(RelationType.class)))
                .thenReturn(false);
        when(graph.findPath(ACTOR.tenantId(), 2L, 1L)).thenReturn(List.of());
        KnowledgeRelationServiceImpl service =
                new KnowledgeRelationServiceImpl(relations, knowledge, graph, spaces);
        when(relations.insert(eq(ACTOR.tenantId()), any(KnowledgeRelationBO.class))).thenReturn(1);
        service.addRelation(ACTOR, 1L, 2L, RelationType.PRE, null);
        verify(relations).insert(eq(ACTOR.tenantId()), any());
        verify(graph).addEdge(eq(ACTOR.tenantId()), eq(1L), eq(2L), eq(RelationType.PRE), eq(1.0));
        when(relations.exists(any(), anyLong(), anyLong(), anyLong(), any(RelationType.class)))
                .thenReturn(true);
        assertThrows(
                ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 2L, RelationType.RELATED, 0.5));
        assertThrows(
                ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 1L, RelationType.PRE, 1.0));
        when(relations.exists(any(), anyLong(), anyLong(), anyLong(), any(RelationType.class)))
                .thenReturn(false);
        when(graph.findPath(ACTOR.tenantId(), 2L, 1L)).thenReturn(List.of(2L, 1L));
        assertThrows(
                ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 2L, RelationType.PRE, 1.0));
        when(knowledge.findById(ACTOR.tenantId(), 2L)).thenReturn(null);
        assertThrows(
                ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 2L, RelationType.RELATED, 1.0));
        when(knowledge.findById(ACTOR.tenantId(), 2L)).thenReturn(knowledge(2L, 8L, "foreign"));
        assertThrows(
                ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 2L, RelationType.RELATED, 1.0));
        assertThrows(ServiceException.class, () -> service.list(null, 1L));
        when(knowledge.findById(ACTOR.tenantId(), 99L)).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.list(ACTOR, 99L));
        when(relations.findBySourceId(ACTOR.tenantId(), 7L, 1L))
                .thenReturn(List.of(relation(1L, 2L, RelationType.PRE)));
        when(relations.findByTargetId(ACTOR.tenantId(), 7L, 1L))
                .thenReturn(List.of(relation(2L, 1L, RelationType.RELATED)));
        service.removeRelation(ACTOR, 1L, 2L, RelationType.PRE);
        service.removeAllRelations(ACTOR, 1L);
        verify(relations).deleteBySourceIdOrTargetId(ACTOR.tenantId(), 7L, 1L);
        verify(graph, atLeast(2)).removeEdge(any(), anyLong(), anyLong(), any(RelationType.class));
    }

    @Test
    void failsWhenRelationInsertAffectsNoRows() {
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeGraph graph = mock(KnowledgeGraph.class);
        KnowledgeSpaceService spaces = mock(KnowledgeSpaceService.class);
        when(knowledge.findById(ACTOR.tenantId(), 1L)).thenReturn(knowledge(1L, 7L, "source"));
        when(knowledge.findById(ACTOR.tenantId(), 2L)).thenReturn(knowledge(2L, 7L, "target"));
        when(relations.exists(any(), anyLong(), anyLong(), anyLong(), any(RelationType.class)))
                .thenReturn(false);
        when(graph.findPath(ACTOR.tenantId(), 2L, 1L)).thenReturn(List.of());
        when(relations.insert(eq(ACTOR.tenantId()), any(KnowledgeRelationBO.class))).thenReturn(0);

        KnowledgeRelationServiceImpl service =
                new KnowledgeRelationServiceImpl(relations, knowledge, graph, spaces);

        assertThrows(
                ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 2L, RelationType.PRE, null));
        verify(graph).findPath(ACTOR.tenantId(), 2L, 1L);
        verify(graph, never()).addEdge(any(), anyLong(), anyLong(), any(), anyDouble());
    }

    @Test
    void listsDistinctDirectionsAndKeepsMissingEndpointMetadataExplicit() {
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeBO source = knowledge(1L, 7L, "source");
        when(knowledge.findById(ACTOR.tenantId(), 1L)).thenReturn(source);
        KnowledgeRelationBO outgoing = relation(1L, 2L, RelationType.PRE);
        KnowledgeRelationBO incoming = relation(3L, 1L, RelationType.RELATED);
        when(relations.findBySourceId(ACTOR.tenantId(), 7L, 1L))
                .thenReturn(List.of(outgoing));
        when(relations.findByTargetId(ACTOR.tenantId(), 7L, 1L))
                .thenReturn(List.of(outgoing, incoming));
        KnowledgeRelationServiceImpl service = new KnowledgeRelationServiceImpl(
                relations, knowledge, mock(KnowledgeGraph.class),
                mock(KnowledgeSpaceService.class));

        var listed = service.list(ACTOR, 1L);

        assertEquals(2, listed.size());
        assertNotNull(listed.getFirst().source());
        assertNull(listed.getFirst().target());
        assertNull(listed.getLast().source());
        assertNotNull(listed.getLast().target());
    }

    @Test
    void relatedViewsSkipDeletedKnowledgeWithoutDroppingValidNeighbors() {
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        when(knowledge.findById(ACTOR.tenantId(), 1L))
                .thenReturn(knowledge(1L, 7L, "source"));
        when(knowledge.findById(ACTOR.tenantId(), 2L))
                .thenReturn(knowledge(2L, 7L, "valid"));
        when(relations.findBySourceIdAndType(ACTOR.tenantId(), 7L, 1L, RelationType.PRE))
                .thenReturn(List.of(relation(1L, 3L, RelationType.PRE), relation(1L, 2L, RelationType.PRE)));
        when(relations.findByTargetIdAndType(ACTOR.tenantId(), 7L, 1L, RelationType.PRE))
                .thenReturn(List.of(relation(3L, 1L, RelationType.PRE), relation(2L, 1L, RelationType.PRE)));
        when(relations.findBySourceIdAndType(ACTOR.tenantId(), 7L, 1L, RelationType.RELATED))
                .thenReturn(List.of(relation(1L, 3L, RelationType.RELATED),
                        relation(1L, 2L, RelationType.RELATED)));
        KnowledgeRelationServiceImpl service = new KnowledgeRelationServiceImpl(
                relations, knowledge, mock(KnowledgeGraph.class),
                mock(KnowledgeSpaceService.class));

        assertEquals(2L, service.getPrerequisites(ACTOR, 1L).getFirst().id());
        assertEquals(2L, service.getSubsequent(ACTOR, 1L).getFirst().id());
        assertEquals(2L, service.getRelated(ACTOR, 1L).getFirst().id());
    }

    @Test
    void addsWeightedNonPrerequisiteAndRejectsIncompleteKnowledge() {
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeGraph graph = mock(KnowledgeGraph.class);
        when(knowledge.findById(ACTOR.tenantId(), 1L))
                .thenReturn(knowledge(1L, 7L, "source"));
        when(knowledge.findById(ACTOR.tenantId(), 2L))
                .thenReturn(knowledge(2L, 7L, "target"));
        when(relations.insert(eq(ACTOR.tenantId()), any(KnowledgeRelationBO.class)))
                .thenReturn(1);
        KnowledgeRelationServiceImpl service = new KnowledgeRelationServiceImpl(
                relations, knowledge, graph, mock(KnowledgeSpaceService.class));

        service.addRelation(ACTOR, 1L, 2L, RelationType.RELATED, 0.4);
        verify(graph).addEdge(ACTOR.tenantId(), 1L, 2L, RelationType.RELATED, 0.4);
        verify(graph, never()).findPath(any(), anyLong(), anyLong());

        when(knowledge.findById(ACTOR.tenantId(), 1L)).thenReturn(null);
        assertThrows(ServiceException.class,
                () -> service.addRelation(ACTOR, 1L, 2L, RelationType.RELATED, 0.4));
        when(knowledge.findById(ACTOR.tenantId(), 1L))
                .thenReturn(knowledge(1L, null, "incomplete"));
        assertThrows(ServiceException.class, () -> service.list(ACTOR, 1L));
    }

    private static KnowledgeBO knowledge(Long id, Long space, String name) {
        KnowledgeBO value = new KnowledgeBO();
        value.setId(id);
        value.setSpaceId(space);
        value.setCode(name);
        value.setName(name);
        return value;
    }

    private static KnowledgeRelationBO relation(Long source, Long target, RelationType type) {
        KnowledgeRelationBO value = new KnowledgeRelationBO();
        value.setSourceId(source);
        value.setTargetId(target);
        value.setRelationType(type);
        value.setWeight(1D);
        return value;
    }
}
