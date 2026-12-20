package com.shiyu.ai.knowledge.implementation.infrastructure.path.impl;

import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePathPort;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.application.service.graph.KnowledgeGraph;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeRepository;
import com.shiyu.ai.knowledge.implementation.infrastructure.path.KnowledgePathService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/**
 * 学习路径服务实现：先校验知识点存在且操作者有其空间的查看权限，再委托内存知识图
 * 做拓扑排序、最短路径与前置筛选；跨空间路径查询直接拒绝。
 */
@Service("knowledgePathServiceImpl")
@RequiredArgsConstructor
public class KnowledgePathServiceImpl implements KnowledgePathService, KnowledgePathPort {

    /**
     * 知识图：提供拓扑排序、最短路径与未掌握前置计算。
     */
    private final KnowledgeGraph knowledgeGraph;
    /**
     * 知识点仓储：校验知识点存在并定位其所属空间。
     */
    private final KnowledgeRepository knowledgeRepository;
    /**
     * 空间服务：校验操作者对知识点所属空间的查看权限。
     */
    private final KnowledgeSpaceService spaceService;

    /**
     * 校验目标知识点存在且操作者可查看其空间后，委托知识图返回目标及其前置节点的拓扑序列。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param targetKnowledgeId 目标知识点标识
     * @return 拓扑排序后的知识点标识序列，含目标本身
     */
    @Override
    public List<Long> generatePath(ActorContext actor, Long targetKnowledgeId) {
        requireAccess(actor, targetKnowledgeId);
        return knowledgeGraph.topologicalSort(actor.tenantId(), targetKnowledgeId);
    }

    /**
     * 校验起终点均存在且可查看、且同属一个空间后，委托知识图沿子边广度优先求最短路径；
     * 跨空间时抛业务异常。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param fromKnowledgeId 起点知识点标识
     * @param toKnowledgeId 终点知识点标识
     * @return 从起点到终点的节点标识序列；不可达时为空列表
     */
    @Override
    public List<Long> findPath(ActorContext actor, Long fromKnowledgeId, Long toKnowledgeId) {
        var from = requireAccess(actor, fromKnowledgeId);
        var to = requireAccess(actor, toKnowledgeId);
        if (!java.util.Objects.equals(from.getSpaceId(), to.getSpaceId())) {
            throw new ServiceException("路径查询只能在同一知识空间内进行");
        }
        return knowledgeGraph.findPath(actor.tenantId(), fromKnowledgeId, toKnowledgeId);
    }

    /**
     * 校验目标知识点存在且操作者可查看其空间后，委托知识图筛出未掌握的前置节点。
     *
     * @param actor 操作者上下文，为 {@code null} 时抛业务异常
     * @param targetKnowledgeId 目标知识点标识
     * @param masteredIds 已掌握的知识点标识集合
     * @return 未掌握的前置节点标识列表
     */
    @Override
    public List<Long> findMissingPrerequisites(
            ActorContext actor, Long targetKnowledgeId, Set<Long> masteredIds) {
        requireAccess(actor, targetKnowledgeId);
        return knowledgeGraph.findMissingPrerequisites(
                actor.tenantId(), targetKnowledgeId, masteredIds);
    }

    private com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO requireAccess(
            ActorContext actor, Long pointId) {
        if (actor == null) {
            throw new ServiceException("actor context is required");
        }
        var point = knowledgeRepository.findById(actor.tenantId(), pointId);
        if (point == null || point.getSpaceId() == null) {
            throw new ServiceException("知识点不存在: " + pointId);
        }
        spaceService.requireAccess(
                point.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return point;
    }
}
