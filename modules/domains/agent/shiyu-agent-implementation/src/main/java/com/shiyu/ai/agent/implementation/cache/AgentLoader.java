package com.shiyu.ai.agent.implementation.cache;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.AgentVersion;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.graph.ConditionEdge;
import com.shiyu.ai.agent.implementation.graph.Graph;
import com.shiyu.ai.agent.implementation.node.NodeFactory;
import com.shiyu.ai.agent.implementation.node.NodeTypeRegistry;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.request.GraphConfigRequest;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.*;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;

/**
 * 从数据库读取 Agent 定义与当前已发布版本，把版本中的 {@code graph_config} JSON 构建为可执行
 * {@code Graph} 并组装 {@code AgentDefinition} 供缓存使用；构建时还会把各节点的必填入参定义
 * 汇总去重后回写到版本与定义的 {@code ext_info.requiredInputs}。
 */
@Slf4j
@Component
public class AgentLoader {

    /** 按节点配置创建节点实例的工厂。 */
    private final NodeFactory nodeFactory;
    /** 读取 Agent 定义、版本并回写 {@code ext_info} 的仓储。 */
    private final AgentAdminRepository agentAdminRepository;

    /**
     * 创建加载器。
     *
     * @param nodeFactory 按节点类型创建节点实例的工厂
     * @param agentAdminRepository 读取 Agent 定义与版本的仓储
     */
    public AgentLoader(NodeFactory nodeFactory, AgentAdminRepository agentAdminRepository) {
        this.nodeFactory = nodeFactory;
        this.agentAdminRepository = agentAdminRepository;
    }

    /**
     * 按租户与 Agent 标识查库加载定义：定义不存在或已停用（{@code status != 1}）、无当前版本、
     * 当前版本不存在或未发布（{@code status != 1}）、版本无 Graph 配置，任一情况返回 {@code null}；
     * 解析或构建抛异常时记录日志并返回 {@code null}。必填入参汇总回写 {@code ext_info} 失败只告警，
     * 不影响返回。返回的定义只包含当前一个版本。
     *
     * @param actor 操作者上下文，提供租户标识
     * @param agentId Agent 标识
     * @return 组装完成的 Agent 定义；不可加载时返回 {@code null}
     */
    public AgentDefinition loadFromDb(ActorContext actor, String agentId) {
        log.info(
                "从数据库加载 Agent: tenantSelected={}, agentIdPresent={}",
                actor.tenantId() != null,
                agentId != null);

        AgentDefBO agentDef = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (agentDef == null || agentDef.getStatus() == null || agentDef.getStatus() != 1) {
            log.warn("Agent 不存在或已停用: agentIdPresent={}", agentId != null);
            return null;
        }

        String versionNumber = agentDef.getCurrentVersion();
        if (versionNumber == null || versionNumber.isEmpty()) {
            log.warn("Agent 没有当前版本: agentIdPresent={}", agentId != null);
            return null;
        }

        AgentVersionBO versionBO =
                agentAdminRepository.selectVersionByAgentIdAndNumber(
                        actor.tenantId(), agentId, versionNumber);
        if (versionBO == null || !Integer.valueOf(1).equals(versionBO.getStatus())) {
            log.warn(
                    "Agent 当前版本不存在或未发布: agentIdPresent={}, versionPresent={}",
                    agentId != null,
                    versionNumber != null);
            return null;
        }

        if (versionBO.getGraphConfig() == null || versionBO.getGraphConfig().isEmpty()) {
            log.warn(
                    "Agent 版本无 Graph 配置: agentIdPresent={}, versionPresent={}",
                    agentId != null,
                    versionNumber != null);
            return null;
        }

        try {
            GraphConfigRequest graphConfig =
                    JSONUtils.parseObject(
                            versionBO.getGraphConfig(),
                            new tools.jackson.core.type.TypeReference<GraphConfigRequest>() {});

            Graph graph = buildGraph(agentId, graphConfig);

            // ===== 提取节点入参定义 → ext_info.requiredInputs =====
            try {
                java.util.List<com.shiyu.ai.agent.contract.node.NodeInputParam> allInputs =
                        new java.util.ArrayList<>();
                for (Map.Entry<String, com.shiyu.ai.agent.contract.node.BaseNode> entry :
                        graph.getNodes().entrySet()) {
                    String nodeId = entry.getKey();
                    com.shiyu.ai.agent.contract.node.BaseNode node = entry.getValue();
                    java.util.List<com.shiyu.ai.agent.contract.node.NodeInputParam> nodeInputs =
                            node.getRequiredInputs();
                    for (com.shiyu.ai.agent.contract.node.NodeInputParam p : nodeInputs) {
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
                // 去重
                java.util.LinkedHashMap<String, com.shiyu.ai.agent.contract.node.NodeInputParam>
                        deduped = new java.util.LinkedHashMap<>();
                for (com.shiyu.ai.agent.contract.node.NodeInputParam p : allInputs) {
                    String key = p.name() + "|" + p.source().name();
                    if (!deduped.containsKey(key)) {
                        deduped.put(key, p);
                    }
                }
                java.util.Map<String, Object> extInfoMap = new java.util.HashMap<>();
                extInfoMap.put("requiredInputs", deduped.values());
                String extInfoJson =
                        com.shiyu.ai.common.foundation.utils.JSONUtils.toJsonString(extInfoMap);

                if (!extInfoJson.equals(versionBO.getExtInfo())) {
                    versionBO.setExtInfo(extInfoJson);
                    agentAdminRepository.updateVersion(actor.tenantId(), versionBO);
                    log.info(
                            "agent_version.ext_info 已更新: agentIdPresent={}, versionPresent={}",
                            agentId != null,
                            versionNumber != null);
                }
                if (!extInfoJson.equals(agentDef.getExtInfo())) {
                    agentDef.setExtInfo(extInfoJson);
                    agentAdminRepository.update(actor.tenantId(), agentDef);
                    log.info("agent_def.ext_info 已同步: agentIdPresent={}", agentId != null);
                }
            } catch (Exception e) {
                log.warn(
                        "提取节点入参定义失败（不影响执行）: agentIdPresent={}, errorType={}, errorMessageLength={}",
                        agentId != null,
                        e.getClass().getSimpleName(),
                        e.getMessage() == null ? 0 : e.getMessage().length());
            }

            AgentVersion agentVersion =
                    AgentVersion.builder()
                            .versionNumber(versionNumber)
                            .description(versionBO.getDescription())
                            .graph(graph)
                            .createdAt(
                                    versionBO
                                            .getCreateTime()
                                            .atZone(ZoneId.systemDefault())
                                            .toInstant()
                                            .toEpochMilli())
                            .build();

            return AgentDefinition.builder()
                    .agentId(agentId)
                    .name(agentDef.getName())
                    .description(agentDef.getDescription())
                    .extInfo(
                            agentDef.getExtInfo() != null
                                    ? JSONUtils.parseObject(
                                            agentDef.getExtInfo(),
                                            new tools.jackson.core.type.TypeReference<
                                                    java.util.Map<String, Object>>() {})
                                    : null)
                    .versions(new HashMap<>(Map.of(agentVersion.getVersionNumber(), agentVersion)))
                    .currentVersion(versionNumber)
                    .createdAt(
                            agentDef.getCreateTime()
                                    .atZone(ZoneId.systemDefault())
                                    .toInstant()
                                    .toEpochMilli())
                    .updatedAt(
                            agentDef.getUpdateTime()
                                    .atZone(ZoneId.systemDefault())
                                    .toInstant()
                                    .toEpochMilli())
                    .build();

        } catch (Exception e) {
            log.error(
                    "从数据库加载 Agent 失败: agentIdPresent={}, errorType={}, errorMessageLength={}",
                    agentId != null,
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
            return null;
        }
    }

    /**
     * 把图配置 DTO 构建为可执行图：逐个节点经工厂创建（任一节点创建失败即抛异常中止）、
     * 加入普通边与条件边（条件边按意图码或评分标志路由），最后 {@code graph.validate()} 校验拓扑。
     * 图名、起止节点缺省时分别回退为 {@code <agentId>_graph} 与空字符串。
     *
     * @param agentId Agent 标识，仅用于缺省图名
     * @param graphConfig 图配置，含节点、普通边与条件边定义
     * @return 构建并校验通过的图
     * @throws RuntimeException 任一节点创建失败时抛出，cause 为原始异常
     */
    public Graph buildGraph(String agentId, GraphConfigRequest graphConfig) {
        String graphName =
                graphConfig.getName() != null ? graphConfig.getName() : agentId + "_graph";
        Graph graph = new Graph();
        graph.setName(graphName);
        graph.setDescription(
                graphConfig.getDescription() != null ? graphConfig.getDescription() : "");
        graph.setStartNode(graphConfig.getStartNode() != null ? graphConfig.getStartNode() : "");
        graph.setEndNode(graphConfig.getEndNode() != null ? graphConfig.getEndNode() : "");

        Map<String, BaseNode> nodes = new HashMap<>();
        if (graphConfig.getNodes() != null) {
            for (Map.Entry<String, GraphConfigRequest.NodeConfigDTO> entry :
                    graphConfig.getNodes().entrySet()) {
                String nodeId = entry.getKey();
                GraphConfigRequest.NodeConfigDTO dto = entry.getValue();
                try {
                    NodeConfig config = buildNodeConfig(nodeId, dto);
                    BaseNode node = nodeFactory.createNode(config);
                    nodes.put(nodeId, node);
                } catch (Exception e) {
                    log.error(
                            "创建节点失败: nodeIdPresent={}, errorType={}, errorMessageLength={}",
                            nodeId != null,
                            e.getClass().getSimpleName(),
                            e.getMessage() == null ? 0 : e.getMessage().length());
                    throw new RuntimeException("创建节点失败: " + nodeId, e);
                }
            }
        }
        graph.addAllNodes(nodes);

        if (graphConfig.getEdges() != null) {
            for (Map.Entry<String, List<String>> entry : graphConfig.getEdges().entrySet()) {
                for (String targetId : entry.getValue()) {
                    graph.addEdge(entry.getKey(), targetId);
                }
            }
        }

        if (graphConfig.getConditionalEdges() != null) {
            for (Map.Entry<String, GraphConfigRequest.ConditionalEdgeDTO> entry :
                    graphConfig.getConditionalEdges().entrySet()) {
                String sourceId = entry.getKey();
                GraphConfigRequest.ConditionalEdgeDTO edgeDto = entry.getValue();
                ConditionEdge conditionEdge = buildConditionEdge(sourceId, edgeDto);
                graph.addConditionalEdge(sourceId, conditionEdge);
            }
        }

        graph.validate();
        log.info("Graph 构建并验证成功: graphNamePresent={}", graphName != null);
        return graph;
    }

    private NodeConfig buildNodeConfig(String nodeId, GraphConfigRequest.NodeConfigDTO dto) {
        NodeType nodeType = NodeType.fromCode(dto.getNodeType());
        Class<? extends NodeConfig> configClass = NodeTypeRegistry.configClass(nodeType);

        Map<String, Object> merged = new LinkedHashMap<>();
        merged.put("nodeId", nodeId);
        merged.put("nodeName", dto.getNodeName() != null ? dto.getNodeName() : nodeId);
        merged.put("description", dto.getDescription() != null ? dto.getDescription() : "");
        merged.put("nodeType", dto.getNodeType());
        merged.put("enabled", dto.getEnabled() != null ? dto.getEnabled() : true);
        merged.put("timeout", dto.getTimeout() != null ? dto.getTimeout() : 30000L);
        merged.put("retryCount", dto.getRetryCount() != null ? dto.getRetryCount() : 0);
        merged.put(
                "retryInterval", dto.getRetryInterval() != null ? dto.getRetryInterval() : 1000L);
        merged.put(
                "errorStrategy", dto.getErrorStrategy() != null ? dto.getErrorStrategy() : "THROW");
        merged.put("logLevel", dto.getLogLevel() != null ? dto.getLogLevel() : "INFO");
        merged.put(
                "properties", dto.getProperties() != null ? dto.getProperties() : new HashMap<>());

        if (dto.getConfig() != null) {
            merged.putAll(dto.getConfig());
        }

        // 图拓扑和工厂类型由外层节点定义提供。
        merged.put("nodeId", nodeId);
        merged.put("nodeType", dto.getNodeType());

        return JSONUtils.convertValue(merged, configClass);
    }

    private ConditionEdge buildConditionEdge(
            String sourceId, GraphConfigRequest.ConditionalEdgeDTO dto) {
        if (dto == null
                || ((dto.getNodeMappings() == null || dto.getNodeMappings().isEmpty())
                        && (dto.getDefaultTarget() == null || dto.getDefaultTarget().isBlank()))) {
            throw new IllegalArgumentException("条件边必须配置映射或默认目标: " + sourceId);
        }
        Map<String, String> mappings =
                dto.getNodeMappings() != null ? dto.getNodeMappings() : new HashMap<>();
        String defaultTarget = dto.getDefaultTarget() != null ? dto.getDefaultTarget() : "";
        String conditionType = dto.getConditionType() != null ? dto.getConditionType() : "";

        return ConditionEdge.builder()
                .from(sourceId)
                .defaultTarget(defaultTarget)
                .nodeMappings(mappings)
                .functionCondition(
                        state -> {
                            if ("SCORE_ROUTING".equals(conditionType)) {
                                // 教育图评分路由：reviewNeeded=true → retry, false → pass。
                                // 该键归教育模块所有（EduFieldKey.REVIEW_NEEDED），框架侧只留这一个有注释的耦合点。
                                Boolean reviewNeeded = (Boolean) state.get("reviewNeeded");
                                return Boolean.TRUE.equals(reviewNeeded) ? "retry" : "pass";
                            }
                            // 默认：意图路由
                            String intentCode = (String) state.getOrDefault(FieldKey.INTENT_CODE.key(), "");
                            return intentCode.isEmpty() ? "UNKNOWN" : intentCode;
                        })
                .build();
    }
}
