package com.shiyu.ai.agent.implementation.service;

import com.shiyu.ai.agent.implementation.request.EdgeRequest;
import com.shiyu.ai.agent.implementation.request.GraphConfigRequest;
import com.shiyu.ai.agent.implementation.request.NodeConfigRequest;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.GraphValidationVO;
import com.shiyu.ai.kernel.context.ActorContext;

/**
 * Agent 版本的图编辑服务：图配置读写与校验、节点/边增删、画布配置。
 *
 * <p>与 {@link AgentVersionService} 的版本生命周期职责分离；图结构修改仅允许在草稿版本上进行，
 * 画布配置不受草稿限制。
 */
public interface AgentGraphEditService {

    // ========== Graph 配置 ==========

    /**
     * 查询指定版本的图配置详情；版本不存在或不属于该 Agent 时返回 null。
     */
    AgentVersionDetailVO getGraphConfig(ActorContext actor, String agentId, Long versionId);

    /**
     * 整体替换草稿版本的图配置并返回更新后的详情；非草稿版本拒绝修改。
     */
    AgentVersionDetailVO updateGraphConfig(
            ActorContext actor, String agentId, Long versionId, GraphConfigRequest request);

    /**
     * 校验图配置结构（节点、边、条件路由与起止节点），返回有效性、错误与警告。
     */
    GraphValidationVO validateGraphConfig(GraphConfigRequest request);

    // ========== 节点管理 ==========

    /**
     * 向草稿版本的图配置中新增或覆盖一个节点。
     */
    void addNode(ActorContext actor, String agentId, Long versionId, NodeConfigRequest request);

    /**
     * 按非空字段局部更新草稿版本中的已有节点；节点不存在时抛错。
     */
    void updateNode(
            ActorContext actor,
            String agentId,
            Long versionId,
            String nodeId,
            NodeConfigRequest request);

    /**
     * 删除草稿版本中的节点，并清理指向它的边、条件路由与起止节点引用。
     */
    void deleteNode(ActorContext actor, String agentId, Long versionId, String nodeId);

    // ========== 边管理 ==========

    /**
     * 向草稿版本新增普通边或条件路由（带 conditionType 时写条件路由）。
     */
    void addEdge(ActorContext actor, String agentId, Long versionId, EdgeRequest request);

    /**
     * 删除草稿版本中指定源到目标的普通边与条件路由去向。
     */
    void deleteEdge(
            ActorContext actor,
            String agentId,
            Long versionId,
            String sourceNodeId,
            String targetNodeId);

    // ========== 画布管理 ==========

    /**
     * 查询指定版本的画布配置 JSON；版本不存在或不属于该 Agent 时返回 null。
     */
    String getCanvasConfig(ActorContext actor, String agentId, Long versionId);

    /**
     * 保存指定版本的画布配置 JSON（不要求草稿状态）。
     */
    void updateCanvasConfig(
            ActorContext actor, String agentId, Long versionId, String canvasConfig);
}
