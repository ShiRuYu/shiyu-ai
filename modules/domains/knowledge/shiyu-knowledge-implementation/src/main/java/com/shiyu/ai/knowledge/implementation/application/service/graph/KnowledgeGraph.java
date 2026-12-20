package com.shiyu.ai.knowledge.implementation.application.service.graph;

import com.shiyu.ai.knowledge.implementation.application.port.graph.GraphStore;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.GraphEdge;
import com.shiyu.ai.knowledge.implementation.domain.GraphNode;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * 知识点图门面：把节点、邻居、遍历与路径查询委托给 GraphStore，并把关系边增删同步过去失效缓存；本身
 * 不持有图数据，父/子/相关方向语义由图存储定义。
 */
@Component
public class KnowledgeGraph {
    /** 图存储端口，全部查询与变更通知的委托对象。 */
    private final GraphStore graphStore;

    /**
     * 注入图存储实现，后续全部查询与变更通知都经它完成。
     *
     * @param graphStore 图存储端口实现
     */
    public KnowledgeGraph(GraphStore graphStore) {
        this.graphStore = graphStore;
    }

    /**
     * 委托图存储按租户与空间隔离的缓存图取节点；不存在或未绑空间时返回 null。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 图节点，不存在时为 null
     */
    public GraphNode getNode(TenantId tenantId, Long id) {
        return graphStore.getNode(tenantId, id);
    }

    /**
     * 委托图存储按租户与空间隔离的缓存图取父节点标识（PRE 前置与 INCLUDE 包含边的目标）；节点不存在
     * 时为空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 父节点标识列表
     */
    public List<Long> parents(TenantId tenantId, Long id) {
        return graphStore.parents(tenantId, id);
    }

    /**
     * 委托图存储按租户与空间隔离的缓存图取子节点标识（以该点为前置的后续点与 NEXT 边目标）；节点不存
     * 在时为空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 子节点标识列表
     */
    public List<Long> children(TenantId tenantId, Long id) {
        return graphStore.children(tenantId, id);
    }

    /**
     * 委托图存储按租户与空间隔离的缓存图取相关节点标识（RELATED/SIMILAR/BELONG 边目标）；节点不存在
     * 时为空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 相关节点标识列表
     */
    public List<Long> related(TenantId tenantId, Long id) {
        return graphStore.related(tenantId, id);
    }

    /**
     * 委托图存储按租户与空间隔离的缓存图取该点全部出边；节点不存在时为空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 出边列表（目标、类型、权重）
     */
    public List<GraphEdge> edges(TenantId tenantId, Long id) {
        return graphStore.edges(tenantId, id);
    }

    /**
     * 委托图存储沿父节点方向拓扑排序，得到先前置后本点的学习顺序，目标点排最后。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 目标知识点标识
     * @return 拓扑序标识列表，含目标点
     */
    public List<Long> topologicalSort(TenantId tenantId, Long id) {
        return graphStore.topologicalSort(tenantId, id);
    }

    /**
     * 委托图存储沿父节点方向深度优先遍历，每点只访问一次，父节点先于本点出现。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 起始知识点标识
     * @return 深度优先访问序标识列表，含起点
     */
    public List<Long> dfs(TenantId tenantId, Long id) {
        return graphStore.dfs(tenantId, id);
    }

    /**
     * 委托图存储沿父节点方向广度优先遍历，逐层展开前置知识。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 起始知识点标识
     * @return 广度优先访问序标识列表，含起点
     */
    public List<Long> bfs(TenantId tenantId, Long id) {
        return graphStore.bfs(tenantId, id);
    }

    /**
     * 委托图存储沿子节点方向查找 from 到 to 的一条最短路径，供前置环检测使用。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param from 路径起点知识点标识
     * @param to 路径终点知识点标识
     * @return 含起终点的路径标识列表；不可达时为空列表
     */
    public List<Long> findPath(TenantId tenantId, Long from, Long to) {
        return graphStore.findPath(tenantId, from, to);
    }

    /**
     * 委托图存储计算尚缺前置：目标拓扑序剔除目标本身与已掌握节点。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 目标知识点标识
     * @param masteredIds 已掌握的知识点标识集合
     * @return 尚缺前置标识列表，按拓扑序排列
     */
    public List<Long> findMissingPrerequisites(TenantId tenantId, Long id, Set<Long> masteredIds) {
        return graphStore.findMissingPrerequisites(tenantId, id, masteredIds);
    }

    /**
     * 把知识点新增/变更通知图存储，使其所在空间的缓存图失效待重建。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param node 新增或变更的图节点，以其标识定位空间
     */
    public void addNode(TenantId tenantId, GraphNode node) {
        graphStore.addNode(tenantId, node);
    }

    /**
     * 把源知识点到目标知识点的新增关系边同步到图存储。
     *
     * @param tenantId 关系所属租户标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 关系类型枚举，如前置、后续、包含、相关、相似或属于
     * @param weight 关系边权重，数值越大表示关联越强
     */
    public void addEdge(
            TenantId tenantId, Long sourceId, Long targetId, RelationType type, double weight) {
        graphStore.addEdge(tenantId, sourceId, targetId, type, weight);
    }

    /**
     * 把源知识点到目标知识点的指定关系边移除同步到图存储。
     *
     * @param tenantId 关系所属租户标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 被移除边的关系类型枚举
     */
    public void removeEdge(TenantId tenantId, Long sourceId, Long targetId, RelationType type) {
        graphStore.removeEdge(tenantId, sourceId, targetId, type);
    }

    /**
     * 把知识点删除通知图存储，使其所在空间的缓存图失效待重建。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 被删除的知识点标识
     */
    public void removeNode(TenantId tenantId, Long id) {
        graphStore.removeNode(tenantId, id);
    }

    /**
     * 委托图存储取父节点（前置与包含方向）的完整节点对象，已不存在的邻居被过滤。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 父节点对象列表
     */
    public List<GraphNode> getParentNodes(TenantId tenantId, Long id) {
        return graphStore.getParentNodes(tenantId, id);
    }

    /**
     * 委托图存储取子节点（后续方向）的完整节点对象，已不存在的邻居被过滤。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 子节点对象列表
     */
    public List<GraphNode> getChildNodes(TenantId tenantId, Long id) {
        return graphStore.getChildNodes(tenantId, id);
    }

    /**
     * 委托图存储取相关节点的完整节点对象，已不存在的邻居被过滤。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 相关节点对象列表
     */
    public List<GraphNode> getRelatedNodes(TenantId tenantId, Long id) {
        return graphStore.getRelatedNodes(tenantId, id);
    }

    /**
     * 使图存储的全部缓存失效，下次读取时按租户与空间重新加载图。
     */
    public void reload() {
        graphStore.loadAll();
    }
}
