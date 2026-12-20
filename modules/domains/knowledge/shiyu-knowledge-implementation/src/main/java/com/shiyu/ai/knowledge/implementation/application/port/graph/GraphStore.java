package com.shiyu.ai.knowledge.implementation.application.port.graph;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.GraphEdge;
import com.shiyu.ai.knowledge.implementation.domain.GraphNode;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;

import java.util.List;
import java.util.Set;

/**
 * 知识点图存储端口：按租户与空间提供节点、邻居与遍历查询，并接收节点/边变更通知以更新或失效缓存；父
 * 节点指前置（PRE）与包含（INCLUDE）边的目标，子节点指后续方向，相关节点指 RELATED/SIMILAR/BELONG 边
 * 的目标。
 */
public interface GraphStore {
    /**
     * 按标识取图节点（含父/子/相关邻居与出边）；节点不存在或未绑定空间时返回 null。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 图节点，不存在时为 null
     */
    GraphNode getNode(TenantId tenantId, Long id);

    /**
     * 取父节点标识：该点 PRE（前置）与 INCLUDE（包含）边的目标集合；节点不存在时返回空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 父节点标识列表
     */
    List<Long> parents(TenantId tenantId, Long id);

    /**
     * 取子节点标识：以该点为前置的后续知识点，加上该点 NEXT 边的目标；节点不存在时返回空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 子节点标识列表
     */
    List<Long> children(TenantId tenantId, Long id);

    /**
     * 取相关节点标识：该点 RELATED、SIMILAR、BELONG 边的目标集合；节点不存在时返回空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 相关节点标识列表
     */
    List<Long> related(TenantId tenantId, Long id);

    /**
     * 取该点的全部出边（目标、关系类型与权重）；节点不存在时返回空列表。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param id 知识点标识
     * @return 出边列表的副本
     */
    List<GraphEdge> edges(TenantId tenantId, Long id);

    /**
     * 通知图存储某知识点已新增或变更，实现据此使该点所在空间的缓存图失效，下次读取时重建。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param node 新增或变更的图节点，以其标识定位所属空间
     */
    void addNode(TenantId tenantId, GraphNode node);

    /**
     * 通知图存储源知识点新增了一条指向目标知识点的有向关系边，实现可据此更新或失效图缓存。
     *
     * @param tenantId 关系所属租户标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 关系类型枚举，如前置、后续、包含、相关、相似或属于
     * @param weight 关系边权重，数值越大表示关联越强
     */
    void addEdge(TenantId tenantId, Long sourceId, Long targetId, RelationType type, double weight);

    /**
     * 通知图存储源知识点到目标知识点的指定关系边已移除，实现可据此更新或失效图缓存。
     *
     * @param tenantId 关系所属租户标识
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 被移除边的关系类型枚举
     */
    void removeEdge(TenantId tenantId, Long sourceId, Long targetId, RelationType type);

    /**
     * 通知图存储知识点已删除，实现据此使该点所在空间的缓存图失效。
     *
     * @param tenantId 图所属租户标识
     * @param id 被删除的知识点标识
     */
    void removeNode(TenantId tenantId, Long id);

    /**
     * 取父节点（PRE 前置与 INCLUDE 包含方向）的完整节点对象，已不存在的邻居被过滤。
     *
     * @param tenantId 图所属租户标识
     * @param id 知识点标识
     * @return 父节点对象列表
     */
    List<GraphNode> getParentNodes(TenantId tenantId, Long id);

    /**
     * 取子节点（后续方向）的完整节点对象，已不存在的邻居被过滤。
     *
     * @param tenantId 图所属租户标识
     * @param id 知识点标识
     * @return 子节点对象列表
     */
    List<GraphNode> getChildNodes(TenantId tenantId, Long id);

    /**
     * 取相关节点（RELATED/SIMILAR/BELONG 方向）的完整节点对象，已不存在的邻居被过滤。
     *
     * @param tenantId 图所属租户标识
     * @param id 知识点标识
     * @return 相关节点对象列表
     */
    List<GraphNode> getRelatedNodes(TenantId tenantId, Long id);

    /**
     * 从根节点沿父节点（前置）方向做拓扑排序，得到先学前置、后学本点的学习顺序，根节点排在最后。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param rootId 目标知识点标识
     * @return 拓扑序的知识点标识列表，含根节点
     */
    List<Long> topologicalSort(TenantId tenantId, Long rootId);

    /**
     * 从起点沿父节点（前置）方向深度优先遍历，每个节点只访问一次，父节点先于本点出现在结果中。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param startId 起始知识点标识
     * @return 深度优先访问序的标识列表，含起点
     */
    List<Long> dfs(TenantId tenantId, Long startId);

    /**
     * 从起点沿父节点（前置）方向广度优先遍历，逐层展开前置知识，每个节点只访问一次。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param startId 起始知识点标识
     * @return 广度优先访问序的标识列表，含起点
     */
    List<Long> bfs(TenantId tenantId, Long startId);

    /**
     * 沿子节点（后续）方向广度优先查找从 from 到 to 的一条最短路径，用于前置环检测等场景。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param from 路径起点知识点标识
     * @param to 路径终点知识点标识
     * @return 含起终点的路径标识列表；不可达时为空列表，起终点相同时只含该点
     */
    List<Long> findPath(TenantId tenantId, Long from, Long to);

    /**
     * 计算学习目标前尚缺的前置知识：取目标的拓扑序，剔除目标本身与已掌握节点。
     *
     * @param tenantId 图所属租户标识，图按租户与空间隔离加载
     * @param targetId 目标知识点标识
     * @param masteredIds 已掌握的知识点标识集合
     * @return 尚缺前置的标识列表，按拓扑序排列
     */
    List<Long> findMissingPrerequisites(TenantId tenantId, Long targetId, Set<Long> masteredIds);

    /**
     * 使全部缓存图失效，下次读取时按租户与空间从仓储重新加载。
     */
    void loadAll();
}
