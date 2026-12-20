package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.knowledge.implementation.domain.RelationType;

import java.util.List;

/**
 * 知识点图关系契约：按前置、后续、相关三类方向查询知识点邻居，并维护关系边的增删；关系只能建在同一空
 * 间内，前置边不得形成循环依赖。
 */
public interface KnowledgeRelationService {

    /**
     * 列出知识点的全部关系边（作为源与目标两端合并去重），要求 VIEWER 权限；每条带两端知识点的简要响
     * 应，已删除端为空。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param knowledgeId 知识点标识
     * @return 关系视图列表
     */
    List<RelationView> list(ActorContext actor, Long knowledgeId);

    /**
     * 查询知识点的前置知识：取以该点为源、类型为 PRE 的边的目标，要求 VIEWER 权限，已删除的目标会被
     * 过滤。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param knowledgeId 知识点标识
     * @return 前置知识点的简要响应列表
     */
    List<KnowledgeResponse> getPrerequisites(ActorContext actor, Long knowledgeId);

    /**
     * 查询以该知识点为前置的后续知识：取以该点为目标、类型为 PRE 的边的源，要求 VIEWER 权限，已删除
     * 的源会被过滤。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param knowledgeId 知识点标识
     * @return 后续知识点的简要响应列表
     */
    List<KnowledgeResponse> getSubsequent(ActorContext actor, Long knowledgeId);

    /**
     * 查询知识点的相关知识：取以该点为源、类型为 RELATED 的边的目标，要求 VIEWER 权限，已删除的目标
     * 会被过滤。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param knowledgeId 知识点标识
     * @return 相关知识点的简要响应列表
     */
    List<KnowledgeResponse> getRelated(ActorContext actor, Long knowledgeId);

    /**
     * 新增知识点关系边：EDITOR 权限，两端须同空间且不得自关联、不得重复；PRE 前置边另做环检测；落库
     * 后同步图存储失效缓存。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 关系类型（PRE 时 target 为 source 的前置）
     * @param weight 边权重，为空取 1.0
     */
    void addRelation(
            ActorContext actor, Long sourceId, Long targetId, RelationType type, Double weight);

    /**
     * 删除指定方向与类型的关系边：EDITOR 权限，删库后同步图存储失效缓存；边不存在时无副作用。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param sourceId 源知识点标识
     * @param targetId 目标知识点标识
     * @param type 要删除的关系类型
     */
    void removeRelation(ActorContext actor, Long sourceId, Long targetId, RelationType type);

    /**
     * 移除知识点的全部关系边（入边与出边）：EDITOR 权限，先查后删并逐条同步图存储失效缓存。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param knowledgeId 知识点标识
     */
    void removeAllRelations(ActorContext actor, Long knowledgeId);

    /**
     * 关系边视图：源/目标标识、关系类型编码、权重及两端知识点的简要响应。
     */
    record RelationView(
            Long sourceId,
            Long targetId,
            String relationType,
            Double weight,
            KnowledgeResponse source,
            KnowledgeResponse target) {}
}
