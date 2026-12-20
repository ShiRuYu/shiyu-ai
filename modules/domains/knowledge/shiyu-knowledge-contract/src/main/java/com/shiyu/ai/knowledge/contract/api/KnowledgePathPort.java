package com.shiyu.ai.knowledge.contract.api;

import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;
import java.util.Set;

/**
 * 跨域只读查询学习路径与未掌握前置知识的端口；actor 限定租户与空间可见范围。
 */
public interface KnowledgePathPort {

    /**
     * 根据目标知识点生成学习路径。
     *
     * @param actor 提供租户隔离与目标知识点所在空间的可见性校验
     * @param targetKnowledgeId 目标知识点 ID
     * @return 从起点到目标知识点的知识点 ID 列表
     */
    List<Long> generatePath(ActorContext actor, Long targetKnowledgeId);

    /**
     * 查询目标知识点尚未掌握的前置知识。
     *
     * @param actor 限定前置查询的租户范围并校验空间可见性
     * @param targetKnowledgeId 目标知识点 ID
     * @param masteredIds 已掌握的知识点 ID 集合
     * @return 尚未掌握的前置知识点 ID 列表
     */
    List<Long> findMissingPrerequisites(
            ActorContext actor, Long targetKnowledgeId, Set<Long> masteredIds);
}
