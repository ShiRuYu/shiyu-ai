package com.shiyu.ai.knowledge.implementation.application.graph;

import com.shiyu.ai.knowledge.implementation.domain.RelationType;
import com.shiyu.ai.knowledge.implementation.infrastructure.graph.MemoryGraphStore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.GraphNode;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeRelationBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

/**
 * 验证内存图存储按租户与空间建图、遍历与失效，并覆盖无空间知识和空遍历根节点。
 */
class MemoryGraphStoreTest {
    private static final TenantId TENANT = new TenantId(7L);

    @Test
    void buildsTenantSpaceGraphAndSupportsTraversalAndInvalidation() {
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        when(knowledge.findById(eq(TENANT), anyLong()))
                .thenAnswer(
                        invocation -> {
                            long id = invocation.getArgument(1);
                            if (id < 1 || id > 3) return null;
                            KnowledgeBO value = new KnowledgeBO();
                            value.setId(id);
                            value.setSpaceId(10L);
                            value.setName("N" + id);
                            value.setCode("n" + id);
                            return value;
                        });
        when(knowledge.findBySpace(TENANT, 10L)).thenReturn(List.of(node(1L), node(2L), node(3L)));
        when(relations.findBySpace(TENANT, 10L))
                .thenReturn(
                        List.of(
                                relation(1L, 2L, RelationType.PRE),
                                relation(2L, 3L, RelationType.NEXT),
                                relation(1L, 3L, RelationType.RELATED),
                                relation(3L, 1L, RelationType.INCLUDE),
                                relation(3L, 2L, null)));
        MemoryGraphStore store = new MemoryGraphStore(knowledge, relations);

        GraphNode first = store.getNode(TENANT, 1L);
        assertNotNull(first);
        assertEquals(List.of(2L), store.parents(TENANT, 1L));
        assertEquals(List.of(1L, 3L), store.children(TENANT, 2L));
        assertEquals(List.of(3L), store.related(TENANT, 1L));
        assertEquals(2, store.edges(TENANT, 1L).size());
        // 未知存量类型加载为 null：边保留但不参与父子/相关分类，且不崩溃
        assertTrue(
                store.edges(TENANT, 3L).stream()
                        .anyMatch(edge -> edge.getTargetId() == 2L && edge.getType() == null));
        assertEquals(List.of(1L), store.parents(TENANT, 3L));
        assertTrue(store.getParentNodes(TENANT, 1L).stream().allMatch(node -> node.getId() == 2L));
        assertEquals(2, store.getChildNodes(TENANT, 2L).size());
        assertEquals(1, store.getRelatedNodes(TENANT, 1L).size());
        assertTrue(store.edges(TENANT, 99L).isEmpty());

        assertEquals(List.of(2L, 1L), store.dfs(TENANT, 1L));
        assertEquals(List.of(1L, 2L), store.bfs(TENANT, 1L));
        assertEquals(List.of(2L, 1L), store.topologicalSort(TENANT, 1L));
        assertEquals(List.of(1L), store.findPath(TENANT, 1L, 1L));
        assertTrue(store.findPath(TENANT, 1L, 99L).isEmpty());
        assertEquals(List.of(2L), store.findMissingPrerequisites(TENANT, 1L, Set.of()));
        assertTrue(store.findMissingPrerequisites(TENANT, 1L, Set.of(2L)).isEmpty());

        store.addNode(TENANT, GraphNode.of(1L, "N1", "n1"));
        store.addEdge(TENANT, 1L, 2L, RelationType.PRE, 1D);
        store.removeEdge(TENANT, 1L, 2L, RelationType.PRE);
        store.removeNode(TENANT, 1L);
        store.loadAll();
        assertNull(store.getNode(TENANT, 99L));
        verify(knowledge, atLeast(1)).findBySpace(TENANT, 10L);
    }

    @Test
    void handlesKnowledgeWithoutSpaceAndNullTraversalRoot() {
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        KnowledgeBO noSpace = new KnowledgeBO();
        noSpace.setId(1L);
        noSpace.setSpaceId(null);
        when(knowledge.findById(TENANT, 1L)).thenReturn(noSpace);
        MemoryGraphStore store = new MemoryGraphStore(knowledge, relations);
        assertNull(store.getNode(TENANT, 1L));
        assertTrue(store.parents(TENANT, 1L).isEmpty());
        assertEquals(List.of(), store.topologicalSort(TENANT, null));
        assertEquals(List.of(), store.dfs(TENANT, null));
    }

    @Test
    void topologicalSortReturnsPrerequisitesBeforeDependentsInChain() {
        KnowledgeRepository knowledge = mock(KnowledgeRepository.class);
        KnowledgeRelationRepository relations = mock(KnowledgeRelationRepository.class);
        when(knowledge.findById(eq(TENANT), anyLong()))
                .thenAnswer(
                        invocation -> {
                            long id = invocation.getArgument(1);
                            return id >= 1 && id <= 3 ? node(id) : null;
                        });
        when(knowledge.findBySpace(TENANT, 10L)).thenReturn(List.of(node(1L), node(2L), node(3L)));
        when(relations.findBySpace(TENANT, 10L))
                .thenReturn(
                        List.of(
                                relation(1L, 2L, RelationType.PRE),
                                relation(2L, 3L, RelationType.PRE)));
        MemoryGraphStore store = new MemoryGraphStore(knowledge, relations);

        // 学习顺序：最深前置在前、目标在最后，与 dfs 同序
        assertEquals(List.of(3L, 2L, 1L), store.topologicalSort(TENANT, 1L));
        assertEquals(store.dfs(TENANT, 1L), store.topologicalSort(TENANT, 1L));
        assertEquals(List.of(3L, 2L), store.findMissingPrerequisites(TENANT, 1L, Set.of()));
        assertEquals(List.of(3L), store.findMissingPrerequisites(TENANT, 1L, Set.of(2L)));
    }

    private static KnowledgeBO node(Long id) {
        KnowledgeBO value = new KnowledgeBO();
        value.setId(id);
        value.setSpaceId(10L);
        value.setName("N" + id);
        value.setCode("n" + id);
        return value;
    }

    private static KnowledgeRelationBO relation(Long source, Long target, RelationType type) {
        KnowledgeRelationBO value = new KnowledgeRelationBO();
        value.setSpaceId(10L);
        value.setSourceId(source);
        value.setTargetId(target);
        value.setRelationType(type);
        value.setWeight(1D);
        return value;
    }
}
