package com.shiyu.ai.knowledge.implementation.infrastructure.graph;

import com.shiyu.ai.knowledge.implementation.application.port.graph.GraphStore;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.GraphEdge;
import com.shiyu.ai.knowledge.implementation.domain.GraphNode;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRelationRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.*;

/**
 * 内存知识图存储：按（租户，知识空间）用 Caffeine 缓存整空间的图（上限 100 个空间、
 * 访问后 15 分钟过期），首次读取时从知识点与关系仓储全量加载并按边类型分类：
 * {@code PRE} 使目标成为源的父节点（前置）并反向登记子节点，{@code INCLUDE} 只登记父节点，
 * {@code NEXT} 登记子节点，{@code RELATED/SIMILAR/BELONG} 登记关联节点；类型为空的边只保留在
 * 边列表中、不参与分类。写操作不直接改图，只失效对应空间的缓存，下次读取时重新加载。
 */
@Slf4j
@Component
public class MemoryGraphStore implements GraphStore {
    /**
     * 知识点仓储：按节点定位所属空间，并全量加载空间内节点。
     */
    private final KnowledgeRepository knowledgeRepository;
    /**
     * 关系仓储：全量加载空间内关系边并分类到各节点。
     */
    private final KnowledgeRelationRepository relationRepository;
    private final Cache<GraphKey, Map<Long, GraphNode>> cache =
            CacheFactory.newCache(
                    "knowledge.memory-graph",
                    builder ->
                            builder.maximumSize(100)
                                    .expireAfterAccess(Duration.ofMinutes(15)));

    /**
     * 注入图加载所需的两个仓储；缓存为空，图在首次读取时才加载。
     *
     * @param knowledgeRepository 知识点仓储
     * @param relationRepository 知识点关系仓储
     */
    public MemoryGraphStore(
            KnowledgeRepository knowledgeRepository,
            KnowledgeRelationRepository relationRepository) {
        this.knowledgeRepository = knowledgeRepository;
        this.relationRepository = relationRepository;
    }

    /**
     * 取节点：先按知识点记录定位其空间，再从该空间的缓存图（未加载则全量加载）中按标识取节点。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 图节点；知识点不存在、无所属空间或不在图中时为 {@code null}
     */
    @Override
    public GraphNode getNode(TenantId tenantId, Long id) {
        return graphForNode(tenantId, id).get(id);
    }

    /**
     * 取父节点标识：{@code PRE} 与 {@code INCLUDE} 边的目标，即该节点的前置/包含方。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 父节点标识的副本；节点不存在时为空列表
     */
    @Override
    public List<Long> parents(TenantId tenantId, Long id) {
        return ids(tenantId, id, NodeList.PARENTS);
    }

    /**
     * 取子节点标识：{@code NEXT} 边的目标，加上以该节点为 {@code PRE} 目标的源节点。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 子节点标识的副本；节点不存在时为空列表
     */
    @Override
    public List<Long> children(TenantId tenantId, Long id) {
        return ids(tenantId, id, NodeList.CHILDREN);
    }

    /**
     * 取关联节点标识：{@code RELATED}、{@code SIMILAR}、{@code BELONG} 边的目标（单向登记，不做反向补全）。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 关联节点标识的副本；节点不存在时为空列表
     */
    @Override
    public List<Long> related(TenantId tenantId, Long id) {
        return ids(tenantId, id, NodeList.RELATED);
    }

    /**
     * 取节点的全部出边（含类型为空、未参与父子/关联分类的边）。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 出边列表的副本；节点不存在时为空列表
     */
    @Override
    public List<GraphEdge> edges(TenantId tenantId, Long id) {
        GraphNode node = getNode(tenantId, id);
        return node == null ? List.of() : List.copyOf(node.getEdges());
    }

    /**
     * 节点新增后使该节点所属空间的缓存图失效，下次读取时从仓储重新加载；本方法不直接写入节点，
     * 节点本身须已由调用方持久化。
     *
     * @param tenantId 节点所属租户标识
     * @param node 新增节点，仅取其标识定位所属空间
     */
    @Override
    public void addNode(TenantId tenantId, GraphNode node) {
        invalidate(tenantId, node.getId());
    }

    /**
     * 关系边新增后使源知识点的缓存图失效，下次读取时从仓储重新加载。
     *
     * @param tenantId 关系所属租户标识
     * @param sourceId 源知识点标识，也是缓存失效的定位节点
     * @param targetId 新增边的目标知识点标识
     * @param type 新增边的关系类型枚举
     * @param weight 新增边的权重
     */
    @Override
    public void addEdge(
            TenantId tenantId, Long sourceId, Long targetId, RelationType type, double weight) {
        invalidate(tenantId, sourceId);
    }

    /**
     * 关系边移除后使源知识点的缓存图失效，下次读取时从仓储重新加载。
     *
     * @param tenantId 关系所属租户标识
     * @param sourceId 源知识点标识，也是缓存失效的定位节点
     * @param targetId 被移除边的目标知识点标识
     * @param type 被移除边的关系类型枚举
     */
    @Override
    public void removeEdge(TenantId tenantId, Long sourceId, Long targetId, RelationType type) {
        invalidate(tenantId, sourceId);
    }

    /**
     * 节点移除后使该节点所属空间的缓存图失效，下次读取时从仓储重新加载；本方法不直接删图内节点。
     *
     * @param tenantId 节点所属租户标识
     * @param id 被移除的知识点标识，据此找到所属空间
     */
    @Override
    public void removeNode(TenantId tenantId, Long id) {
        invalidate(tenantId, id);
    }

    /**
     * 取父节点对象：先取父节点标识再逐个解析为节点，指向已不存在节点的悬空标识被过滤掉。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 父节点列表；无父节点或节点不存在时为空列表
     */
    @Override
    public List<GraphNode> getParentNodes(TenantId tenantId, Long id) {
        return nodes(tenantId, parents(tenantId, id));
    }

    /**
     * 取子节点对象：先取子节点标识再逐个解析为节点，指向已不存在节点的悬空标识被过滤掉。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 子节点列表；无子节点或节点不存在时为空列表
     */
    @Override
    public List<GraphNode> getChildNodes(TenantId tenantId, Long id) {
        return nodes(tenantId, children(tenantId, id));
    }

    /**
     * 取关联节点对象：先取关联节点标识再逐个解析为节点，指向已不存在节点的悬空标识被过滤掉。
     *
     * @param tenantId 节点所属租户标识
     * @param id 知识点标识
     * @return 关联节点列表；无关联节点或节点不存在时为空列表
     */
    @Override
    public List<GraphNode> getRelatedNodes(TenantId tenantId, Long id) {
        return nodes(tenantId, related(tenantId, id));
    }

    /**
     * 沿父边深度优先收集根节点及其全部前置节点（访问集去重，环不会死循环）：后序登记使
     * 前置节点排在依赖它的节点之前、根节点在最后，即先学前置后学本点的学习顺序，与
     * {@link #dfs} 同序。
     *
     * @param tenantId 节点所属租户标识
     * @param rootId 根知识点标识；为 {@code null} 时返回空列表
     * @return 学习顺序的拓扑序列，含根节点本身（排在最后）
     */
    @Override
    public List<Long> topologicalSort(TenantId tenantId, Long rootId) {
        List<Long> result = new ArrayList<>();
        visit(tenantId, rootId, new HashSet<>(), result);
        return result;
    }

    /**
     * 沿父边（前置方向）深度优先遍历：先递归全部父节点再登记当前节点，故前置节点排在
     * 依赖它的节点之前，起始节点在最后；访问集去重，环不会死循环。
     *
     * @param tenantId 节点所属租户标识
     * @param startId 起始知识点标识；为 {@code null} 时返回空列表
     * @return 深度优先访问序列，含起始节点本身
     */
    @Override
    public List<Long> dfs(TenantId tenantId, Long startId) {
        List<Long> result = new ArrayList<>();
        visit(tenantId, startId, new HashSet<>(), result);
        return result;
    }

    /**
     * 沿父边（前置方向）广度优先遍历：起始节点先行，其后按层展开各层父节点；
     * 访问集去重，同一节点只出现一次。
     *
     * @param tenantId 节点所属租户标识
     * @param startId 起始知识点标识
     * @return 广度优先访问序列，含起始节点本身
     */
    @Override
    public List<Long> bfs(TenantId tenantId, Long startId) {
        List<Long> result = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Queue<Long> queue = new LinkedList<>();
        queue.add(startId);
        visited.add(startId);
        while (!queue.isEmpty()) {
            Long current = queue.remove();
            result.add(current);
            for (Long parent : parents(tenantId, current))
                if (visited.add(parent)) queue.add(parent);
        }
        return result;
    }

    /**
     * 沿子边广度优先查找从起点到终点的最短路径（边数最少），用前驱表回溯还原；
     * 起点与终点相同时返回只含该节点的列表。
     *
     * @param tenantId 节点所属租户标识
     * @param from 起点知识点标识
     * @param to 终点知识点标识
     * @return 从起点到终点的节点标识序列；不可达时为空列表
     */
    @Override
    public List<Long> findPath(TenantId tenantId, Long from, Long to) {
        Map<Long, Long> previous = new HashMap<>();
        Set<Long> visited = new HashSet<>();
        Queue<Long> queue = new LinkedList<>();
        queue.add(from);
        visited.add(from);
        while (!queue.isEmpty()) {
            Long current = queue.remove();
            if (Objects.equals(current, to)) {
                List<Long> path = new ArrayList<>();
                for (Long value = to; value != null; value = previous.get(value)) path.add(value);
                Collections.reverse(path);
                return path;
            }
            for (Long child : children(tenantId, current)) {
                if (visited.add(child)) {
                    previous.put(child, current);
                    queue.add(child);
                }
            }
        }
        return List.of();
    }

    /**
     * 求尚未掌握的前置节点：取根节点的拓扑序列，去掉根节点本身与已掌握集合中的节点，
     * 其余即还需补学的前置知识点（顺序同 {@link #topologicalSort} 的学习顺序，前置在前）。
     *
     * @param tenantId 节点所属租户标识
     * @param targetId 目标知识点标识
     * @param masteredIds 已掌握的知识点标识集合，须非 {@code null}
     * @return 未掌握的前置节点标识列表
     */
    @Override
    public List<Long> findMissingPrerequisites(
            TenantId tenantId, Long targetId, Set<Long> masteredIds) {
        return topologicalSort(tenantId, targetId).stream()
                .filter(id -> !Objects.equals(id, targetId))
                .filter(id -> !masteredIds.contains(id))
                .toList();
    }

    /**
     * 失效全部空间的缓存图，下次读取各空间时从仓储重新加载；本方法不预先加载任何图。
     */
    @Override
    public void loadAll() {
        cache.invalidateAll();
    }

    private List<Long> ids(TenantId tenantId, Long id, NodeList type) {
        GraphNode node = getNode(tenantId, id);
        if (node == null) return List.of();
        return switch (type) {
            case PARENTS -> List.copyOf(node.getParentIds());
            case CHILDREN -> List.copyOf(node.getChildIds());
            case RELATED -> List.copyOf(node.getRelatedIds());
        };
    }

    private List<GraphNode> nodes(TenantId tenantId, List<Long> ids) {
        return ids.stream().map(id -> getNode(tenantId, id)).filter(Objects::nonNull).toList();
    }

    private void visit(TenantId tenantId, Long id, Set<Long> visited, List<Long> result) {
        if (id == null || !visited.add(id)) return;
        for (Long parentId : parents(tenantId, id)) visit(tenantId, parentId, visited, result);
        result.add(id);
    }

    private Map<Long, GraphNode> graphForNode(TenantId tenantId, Long nodeId) {
        KnowledgeBO knowledge = knowledgeRepository.findById(tenantId, nodeId);
        if (knowledge == null || knowledge.getSpaceId() == null) return Map.of();
        return cache.get(
                new GraphKey(tenantId.value(), knowledge.getSpaceId()),
                ignored -> load(tenantId, knowledge.getSpaceId()));
    }

    private Map<Long, GraphNode> load(TenantId tenantId, Long spaceId) {
        Map<Long, GraphNode> nodes = new HashMap<>();
        for (KnowledgeBO knowledge : knowledgeRepository.findBySpace(tenantId, spaceId)) {
            nodes.put(
                    knowledge.getId(),
                    GraphNode.of(knowledge.getId(), knowledge.getName(), knowledge.getCode()));
        }
        relationRepository
                .findBySpace(tenantId, spaceId)
                .forEach(
                        relation -> {
                            GraphNode source = nodes.get(relation.getSourceId());
                            if (source == null) return;
                            source.getEdges()
                                    .add(
                                            new GraphEdge(
                                                    relation.getTargetId(),
                                                    relation.getRelationType(),
                                                    relation.getWeight()));
                            RelationType type = relation.getRelationType();
                            if (type == null) {
                                log.warn(
                                        "知识图边关系类型未知，保留边但跳过父子/相关分类: tenantId={}, spaceId={}, sourceId={}, targetId={}",
                                        tenantId.value(),
                                        spaceId,
                                        relation.getSourceId(),
                                        relation.getTargetId());
                            } else {
                                switch (type) {
                                    case PRE -> {
                                        source.getParentIds().add(relation.getTargetId());
                                        GraphNode target = nodes.get(relation.getTargetId());
                                        if (target != null)
                                            target.getChildIds().add(relation.getSourceId());
                                    }
                                    case NEXT -> source.getChildIds().add(relation.getTargetId());
                                    case RELATED, SIMILAR, BELONG ->
                                            source.getRelatedIds().add(relation.getTargetId());
                                    case INCLUDE ->
                                            source.getParentIds().add(relation.getTargetId());
                                }
                            }
                        });
        return nodes;
    }

    private void invalidate(TenantId tenantId, Long nodeId) {
        KnowledgeBO knowledge = knowledgeRepository.findById(tenantId, nodeId);
        if (knowledge != null)
            cache.invalidate(new GraphKey(tenantId.value(), knowledge.getSpaceId()));
    }

    /**
     * 邻接标识列表的类别选择：父节点、子节点或关联节点。
     */
    private enum NodeList {
        PARENTS,
        CHILDREN,
        RELATED
    }

    /**
     * 缓存键：租户标识与知识空间标识的组合，一空间一份缓存图。
     */
    private record GraphKey(Long tenantId, Long spaceId) {}
}
