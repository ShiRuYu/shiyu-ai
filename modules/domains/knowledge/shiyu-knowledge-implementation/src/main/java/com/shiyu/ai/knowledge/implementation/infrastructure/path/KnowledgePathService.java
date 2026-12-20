package com.shiyu.ai.knowledge.implementation.infrastructure.path;

import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;
import java.util.Set;

/**
 * 知识学习路径服务：基于知识点前置关系图，为目标知识点生成前置序列、查找两点间路径、
 * 以及筛出尚未掌握的前置节点；所有方法先校验操作者对目标空间的查看权限。
 */
public interface KnowledgePathService {

    /**
     * 生成到目标知识点的学习路径：目标及其全部前置节点的拓扑序列。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param targetKnowledgeId 目标知识点标识
     * @return 拓扑排序后的知识点标识序列，含目标本身
     */
    List<Long> generatePath(ActorContext actor, Long targetKnowledgeId);

    /**
     * 查找两个知识点之间沿子边（后续方向）的最短路径；两点须在同一知识空间内。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param fromKnowledgeId 起点知识点标识
     * @param toKnowledgeId 终点知识点标识
     * @return 从起点到终点的节点标识序列；不可达时为空列表
     */
    List<Long> findPath(ActorContext actor, Long fromKnowledgeId, Long toKnowledgeId);

    /**
     * 筛出目标知识点尚未掌握的前置节点：拓扑序列去掉目标本身与已掌握集合后的剩余部分。
     *
     * @param actor 操作者上下文，提供租户身份并用于空间权限校验
     * @param targetKnowledgeId 目标知识点标识
     * @param masteredIds 已掌握的知识点标识集合
     * @return 未掌握的前置节点标识列表
     */
    List<Long> findMissingPrerequisites(
            ActorContext actor, Long targetKnowledgeId, Set<Long> masteredIds);
}
