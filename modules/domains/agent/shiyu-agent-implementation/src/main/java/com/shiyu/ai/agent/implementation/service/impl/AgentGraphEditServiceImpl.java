package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.graph.AgentGraphConfigValidator;
import com.shiyu.ai.agent.implementation.node.NodeFactory;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.request.EdgeRequest;
import com.shiyu.ai.agent.implementation.request.GraphConfigRequest;
import com.shiyu.ai.agent.implementation.request.NodeConfigRequest;
import com.shiyu.ai.agent.implementation.service.AgentGraphEditService;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.GraphValidationVO;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Agent 版本图编辑服务实现：图配置读写与校验、节点/边增删、画布配置。
 *
 * <p>图结构修改仅允许在草稿版本上进行；保存图配置时同步提取节点必填入参到版本 extInfo。
 * 版本生命周期由 {@link AgentVersionServiceImpl} 承担，两者共享 {@link AgentVersionSupport}。
 */
@Slf4j
@Service
public class AgentGraphEditServiceImpl implements AgentGraphEditService {

    private final AgentAdminRepository agentAdminRepository;
    private final NodeFactory nodeFactory;
    private final AgentVersionSupport support;

    /**
     * 创建图编辑服务。
     *
     * @param agentAdminRepository Agent 定义与版本仓储。
     * @param agentService Agent 服务，用于图变更后失效运行时缓存。
     * @param nodeFactory 节点工厂，用于保存图配置时提取节点必填入参。
     */
    public AgentGraphEditServiceImpl(
            AgentAdminRepository agentAdminRepository,
            AgentService agentService,
            NodeFactory nodeFactory) {
        this.agentAdminRepository = agentAdminRepository;
        this.nodeFactory = nodeFactory;
        this.support = new AgentVersionSupport(agentAdminRepository, agentService);
    }

    // ======================== Graph 配置 ========================

    /**
     * 查询指定版本的图配置详情；版本不存在或不属于该 Agent 时返回 null。
     */
    @Override
    public AgentVersionDetailVO getGraphConfig(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId)) return null;
        return support.toVersionDetailVO(v);
    }

    /**
     * 整体替换草稿版本的图配置并返回更新后的详情；非草稿版本拒绝修改。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AgentVersionDetailVO updateGraphConfig(
            ActorContext actor, String agentId, Long versionId, GraphConfigRequest request) {
        AgentVersionBO v = support.getDraftVersionOrThrow(actor, agentId, versionId);
        try {
            String json = JSONUtils.toJsonString(request);
            v.setGraphConfig(json);
            v.setUpdateTime(LocalDateTime.now());
            agentAdminRepository.updateVersion(actor.tenantId(), v);
            support.evictAgentCache(actor, agentId);
        } catch (Exception e) {
            throw new RuntimeException("序列化Graph配置失败", e);
        }
        return support.toVersionDetailVO(v);
    }

    /**
     * 校验图配置结构（节点、边、条件路由与起止节点），返回有效性、错误与警告。
     */
    @Override
    public GraphValidationVO validateGraphConfig(GraphConfigRequest request) {
        return AgentGraphConfigValidator.validate(request);
    }

    // ======================== 节点管理 ========================

    /**
     * 向草稿版本的图配置中新增或覆盖一个节点。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addNode(
            ActorContext actor, String agentId, Long versionId, NodeConfigRequest request) {
        AgentVersionBO v = support.getDraftVersionOrThrow(actor, agentId, versionId);
        Map<String, Object> graphData = parseGraphConfig(v.getGraphConfig());
        Map<String, Object> nodes = AgentVersionSupport.getMap(graphData, "nodes");
        Map<String, Object> nodeConfig = new LinkedHashMap<>();
        nodeConfig.put("nodeName", request.getNodeName());
        nodeConfig.put(
                "description", request.getDescription() != null ? request.getDescription() : "");
        nodeConfig.put("nodeType", request.getNodeType());
        nodeConfig.put("enabled", request.getEnabled() != null ? request.getEnabled() : true);
        nodeConfig.put("timeout", request.getTimeout() != null ? request.getTimeout() : 30000L);
        nodeConfig.put("retryCount", request.getRetryCount() != null ? request.getRetryCount() : 0);
        nodeConfig.put(
                "retryInterval",
                request.getRetryInterval() != null ? request.getRetryInterval() : 1000L);
        nodeConfig.put(
                "errorStrategy",
                request.getErrorStrategy() != null ? request.getErrorStrategy() : "THROW");
        nodeConfig.put("logLevel", request.getLogLevel() != null ? request.getLogLevel() : "INFO");
        nodeConfig.put(
                "properties",
                request.getProperties() != null ? request.getProperties() : new HashMap<>());
        nodeConfig.put(
                "config", request.getConfig() != null ? request.getConfig() : new HashMap<>());
        nodes.put(request.getNodeId(), nodeConfig);
        saveGraphConfig(actor, v, graphData);
    }

    /**
     * 按非空字段局部更新草稿版本中的已有节点；节点不存在时抛错。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateNode(
            ActorContext actor,
            String agentId,
            Long versionId,
            String nodeId,
            NodeConfigRequest request) {
        AgentVersionBO v = support.getDraftVersionOrThrow(actor, agentId, versionId);
        Map<String, Object> graphData = parseGraphConfig(v.getGraphConfig());
        Map<String, Object> nodes = AgentVersionSupport.getMap(graphData, "nodes");
        if (!nodes.containsKey(nodeId)) throw new IllegalArgumentException("节点不存在: " + nodeId);

        @SuppressWarnings("unchecked")
        Map<String, Object> nodeConfig = (Map<String, Object>) nodes.get(nodeId);
        if (request.getNodeName() != null) nodeConfig.put("nodeName", request.getNodeName());
        if (request.getDescription() != null)
            nodeConfig.put("description", request.getDescription());
        if (request.getNodeType() != null) nodeConfig.put("nodeType", request.getNodeType());
        if (request.getEnabled() != null) nodeConfig.put("enabled", request.getEnabled());
        if (request.getTimeout() != null) nodeConfig.put("timeout", request.getTimeout());
        if (request.getRetryCount() != null) nodeConfig.put("retryCount", request.getRetryCount());
        if (request.getRetryInterval() != null)
            nodeConfig.put("retryInterval", request.getRetryInterval());
        if (request.getErrorStrategy() != null)
            nodeConfig.put("errorStrategy", request.getErrorStrategy());
        if (request.getLogLevel() != null) nodeConfig.put("logLevel", request.getLogLevel());
        if (request.getProperties() != null) nodeConfig.put("properties", request.getProperties());
        if (request.getConfig() != null) nodeConfig.put("config", request.getConfig());

        saveGraphConfig(actor, v, graphData);
    }

    /**
     * 删除草稿版本中的节点，并清理指向它的边、条件路由与起止节点引用。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public void deleteNode(ActorContext actor, String agentId, Long versionId, String nodeId) {
        AgentVersionBO v = support.getDraftVersionOrThrow(actor, agentId, versionId);
        Map<String, Object> graphData = parseGraphConfig(v.getGraphConfig());
        Map<String, Object> nodes = AgentVersionSupport.getMap(graphData, "nodes");
        nodes.remove(nodeId);

        Map<String, Object> edges = AgentVersionSupport.getMap(graphData, "edges");
        edges.remove(nodeId);
        for (var edge = edges.entrySet().iterator(); edge.hasNext();) {
            Object value = edge.next().getValue();
            if (value instanceof List) {
                List<String> targets = (List<String>) value;
                targets.remove(nodeId);
                if (targets.isEmpty()) edge.remove();
            }
        }

        Map<String, Object> conditionalEdges =
                AgentVersionSupport.getMap(graphData, "conditionalEdges");
        conditionalEdges.remove(nodeId);
        for (var route = conditionalEdges.entrySet().iterator(); route.hasNext();) {
            Object value = route.next().getValue();
            if (value instanceof Map<?, ?> config) {
                Map<String, Object> conditionalConfig = (Map<String, Object>) config;
                if (nodeId.equals(conditionalConfig.get("defaultTarget"))) {
                    conditionalConfig.remove("defaultTarget");
                }
                Object mappings = conditionalConfig.get("nodeMappings");
                if (mappings instanceof Map<?, ?> nodeMappings) {
                    nodeMappings.values().removeIf(nodeId::equals);
                }
                Object defaultTarget = conditionalConfig.get("defaultTarget");
                if ((defaultTarget == null || String.valueOf(defaultTarget).isBlank())
                        && (!(mappings instanceof Map<?, ?> nodeMappings)
                                || nodeMappings.isEmpty())) {
                    route.remove();
                }
            }
        }

        if (nodeId.equals(graphData.get("startNode"))) graphData.remove("startNode");
        if (nodeId.equals(graphData.get("endNode"))) graphData.remove("endNode");

        saveGraphConfig(actor, v, graphData);
    }

    // ======================== 边管理 ========================

    /**
     * 向草稿版本新增普通边或条件路由（带 conditionType 时写条件路由）。
     * edgeType 为空时不校验；为 normal/conditional 时须与 conditionType 是否存在一致，
     * 未知取值或两者冲突时抛错，避免边类型标记与实际落图结构不符。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public void addEdge(ActorContext actor, String agentId, Long versionId, EdgeRequest request) {
        AgentVersionBO v = support.getDraftVersionOrThrow(actor, agentId, versionId);
        Map<String, Object> graphData = parseGraphConfig(v.getGraphConfig());
        validateEdgeType(request);

        if (request.getConditionType() != null) {
            Map<String, Object> conditionalEdges =
                AgentVersionSupport.getMap(graphData, "conditionalEdges");
            Map<String, Object> condConfig = new LinkedHashMap<>();
            condConfig.put("defaultTarget", request.getDefaultTarget());
            condConfig.put(
                    "nodeMappings",
                    request.getConditionMappings() != null
                            ? request.getConditionMappings()
                            : new HashMap<>());
            condConfig.put("conditionType", request.getConditionType());
            conditionalEdges.put(request.getSourceNodeId(), condConfig);
        } else {
            Map<String, Object> edges = AgentVersionSupport.getMap(graphData, "edges");
            List<String> targets =
                    (List<String>)
                            edges.computeIfAbsent(
                                    request.getSourceNodeId(), k -> new ArrayList<>());
            if (!targets.contains(request.getTargetNodeId())) {
                targets.add(request.getTargetNodeId());
            }
        }

        saveGraphConfig(actor, v, graphData);
    }

    private static void validateEdgeType(EdgeRequest request) {
        String edgeType = request.getEdgeType();
        if (edgeType == null || edgeType.isBlank()) return;
        switch (edgeType.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "normal" -> {
                if (request.getConditionType() != null)
                    throw new IllegalArgumentException("普通边不能同时提供 conditionType");
            }
            case "conditional" -> {
                if (request.getConditionType() == null)
                    throw new IllegalArgumentException("条件边须提供 conditionType");
            }
            default -> throw new IllegalArgumentException("未知边类型: " + edgeType);
        }
    }

    /**
     * 删除草稿版本中指定源到目标的普通边与条件路由去向。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    @SuppressWarnings("unchecked")
    public void deleteEdge(
            ActorContext actor,
            String agentId,
            Long versionId,
            String sourceNodeId,
            String targetNodeId) {
        AgentVersionBO v = support.getDraftVersionOrThrow(actor, agentId, versionId);
        Map<String, Object> graphData = parseGraphConfig(v.getGraphConfig());

        Map<String, Object> edges = AgentVersionSupport.getMap(graphData, "edges");
        Object targets = edges.get(sourceNodeId);
        if (targets instanceof List) {
            ((List<String>) targets).remove(targetNodeId);
            if (((List<String>) targets).isEmpty()) {
                edges.remove(sourceNodeId);
            }
        }

        Map<String, Object> conditionalEdges =
                AgentVersionSupport.getMap(graphData, "conditionalEdges");
        Object routeValue = conditionalEdges.get(sourceNodeId);
        if (routeValue instanceof Map<?, ?> route) {
            Map<String, Object> config = (Map<String, Object>) route;
            if (Objects.equals(config.get("defaultTarget"), targetNodeId)) {
                config.remove("defaultTarget");
            }
            Object rawMappings = config.get("nodeMappings");
            if (rawMappings instanceof Map<?, ?> mappings) {
                ((Map<String, String>) mappings).values()
                        .removeIf(destination -> Objects.equals(destination, targetNodeId));
            }
            Object defaultTarget = config.get("defaultTarget");
            if ((defaultTarget == null || String.valueOf(defaultTarget).isBlank())
                    && (!(rawMappings instanceof Map<?, ?> mappings) || mappings.isEmpty())) {
                conditionalEdges.remove(sourceNodeId);
            }
        }

        saveGraphConfig(actor, v, graphData);
    }

    // ======================== 画布管理 ========================

    /**
     * 查询指定版本的画布配置 JSON；版本不存在或不属于该 Agent 时返回 null。
     */
    @Override
    public String getCanvasConfig(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId)) return null;
        return v.getCanvasConfig();
    }

    /**
     * 保存指定版本的画布配置 JSON（不要求草稿状态）。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateCanvasConfig(
            ActorContext actor, String agentId, Long versionId, String canvasConfig) {
        AgentVersionBO v = support.getVersionOrThrow(actor, agentId, versionId);
        v.setCanvasConfig(canvasConfig);
        v.setUpdateTime(LocalDateTime.now());
        agentAdminRepository.updateVersion(actor.tenantId(), v);
    }

    // ======================== 内部方法 ========================

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseGraphConfig(String graphConfig) {
        if (graphConfig == null || graphConfig.isEmpty()) {
            Map<String, Object> empty = new LinkedHashMap<>();
            empty.put("nodes", new LinkedHashMap<>());
            empty.put("edges", new LinkedHashMap<>());
            empty.put("conditionalEdges", new LinkedHashMap<>());
            return empty;
        }
        try {
            return JSONUtils.parseObject(
                    graphConfig,
                    new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            throw new RuntimeException("解析Graph配置失败", e);
        }
    }

    @SuppressWarnings("unchecked")
    private void saveGraphConfig(
            ActorContext actor, AgentVersionBO v, Map<String, Object> graphData) {
        try {
            v.setGraphConfig(JSONUtils.toJsonString(graphData));
            v.setUpdateTime(LocalDateTime.now());
            // 提取 ext_info.requiredInputs
            try {
                List<com.shiyu.ai.agent.contract.node.NodeInputParam> allInputs = new ArrayList<>();
                Map<String, Object> nodes = (Map<String, Object>) graphData.get("nodes");
                if (nodes != null) {
                    for (String nodeId : nodes.keySet()) {
                        try {
                            Map<String, Object> nodeData = (Map<String, Object>) nodes.get(nodeId);
                            String nodeTypeStr = (String) nodeData.get("nodeType");
                            if (nodeTypeStr != null) {
                                com.shiyu.ai.agent.contract.node.NodeType nt =
                                        com.shiyu.ai.agent.contract.node.NodeType.fromCode(
                                                nodeTypeStr);
                                com.shiyu.ai.agent.contract.node.NodeConfig cfg =
                                        new com.shiyu.ai.agent.contract.node.NodeConfig();
                                cfg.setNodeId(nodeId);
                                cfg.setNodeType(nt);
                                com.shiyu.ai.agent.contract.node.BaseNode node =
                                        nodeFactory.createNode(cfg);
                                if (node != null) {
                                    List<com.shiyu.ai.agent.contract.node.NodeInputParam> inputs =
                                            node.getRequiredInputs();
                                    for (com.shiyu.ai.agent.contract.node.NodeInputParam p :
                                            inputs) {
                                        allInputs.add(
                                                new com.shiyu.ai.agent.contract.node.NodeInputParam(
                                                        p.name(),
                                                        p.type(),
                                                        p.source(),
                                                        p.required(),
                                                        "[" + nodeId + "] " + p.description(),
                                                        p.defaultValue()));
                                    }
                                }
                            }
                        } catch (Exception ex) {
                            log.warn(
                                    "获取节点入参定义失败: nodeIdPresent={}, errorType={},"
                                            + " errorMessageLength={}",
                                    nodeId != null,
                                    ex.getClass().getSimpleName(),
                                    ex.getMessage() == null ? 0 : ex.getMessage().length());
                        }
                    }
                }
                // 去重
                LinkedHashMap<String, com.shiyu.ai.agent.contract.node.NodeInputParam> deduped =
                        new LinkedHashMap<>();
                for (com.shiyu.ai.agent.contract.node.NodeInputParam p : allInputs) {
                    String key = p.name() + "|" + p.source().name();
                    if (!deduped.containsKey(key)) deduped.put(key, p);
                }
                Map<String, Object> extInfoMap = new HashMap<>();
                extInfoMap.put("requiredInputs", deduped.values());
                v.setExtInfo(JSONUtils.toJsonString(extInfoMap));
            } catch (Exception ex) {
                log.warn("提取节点入参定义失败（不影响保存）", ex);
            }
            agentAdminRepository.updateVersion(actor.tenantId(), v);
            support.evictAgentCache(actor, v.getAgentId());
        } catch (Exception e) {
            throw new RuntimeException("保存Graph配置失败", e);
        }
    }
}
