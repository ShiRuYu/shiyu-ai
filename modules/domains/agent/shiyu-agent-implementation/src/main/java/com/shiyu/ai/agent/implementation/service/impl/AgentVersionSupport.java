package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.agent.implementation.domain.enums.AgentVersionStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 版本生命周期与图编辑两服务共享的包内助手：版本定位、草稿校验、运行时缓存失效与 VO 组装。
 *
 * <p>无状态（仅持有仓储与 Agent 服务引用），两服务各自构造一个实例，不注册为 Spring Bean。
 */
@Slf4j
final class AgentVersionSupport {

    private final AgentAdminRepository agentAdminRepository;
    private final AgentService agentService;

    AgentVersionSupport(AgentAdminRepository agentAdminRepository, AgentService agentService) {
        this.agentAdminRepository = agentAdminRepository;
        this.agentService = agentService;
    }

    /** 按租户与所属 Agent 定位版本；不存在或不属于该 Agent 时抛错。 */
    AgentVersionBO getVersionOrThrow(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId)) {
            throw new IllegalArgumentException("版本不存在: " + versionId);
        }
        return v;
    }

    /** 定位版本并要求其为草稿状态（图结构修改的前置条件）。 */
    AgentVersionBO getDraftVersionOrThrow(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO version = getVersionOrThrow(actor, agentId, versionId);
        if (!AgentVersionStatus.DRAFT.getCode().equals(version.getStatus()))
            throw new IllegalArgumentException("只有草稿版本可以修改 Graph");
        return version;
    }

    /** 版本数据变更后失效该 Agent 的运行时缓存。 */
    void evictAgentCache(ActorContext actor, String agentId) {
        agentService.evictRuntimeCache(actor, agentId);
    }

    /** 组装版本列表项 VO（含状态描述）。 */
    AgentVersionVO toVersionVO(AgentVersionBO v) {
        return AgentVersionVO.builder()
                .id(v.getId())
                .agentId(v.getAgentId())
                .versionNumber(v.getVersionNumber())
                .description(v.getDescription())
                .status(v.getStatus())
                .statusDesc(statusDescription(v.getStatus()))
                .createTime(v.getCreateTime())
                .updateTime(v.getUpdateTime())
                .build();
    }

    /** 组装版本详情 VO，解析图配置 JSON 为结构化图视图；解析失败时图视图为空。 */
    AgentVersionDetailVO toVersionDetailVO(AgentVersionBO v) {
        AgentVersionDetailVO.GraphConfigVO graphVO = null;
        if (v.getGraphConfig() != null && !v.getGraphConfig().isEmpty()) {
            try {
                Map<String, Object> graphData =
                        JSONUtils.parseObject(
                                v.getGraphConfig(),
                                new tools.jackson.core.type.TypeReference<
                                        Map<String, Object>>() {});
                graphVO =
                        AgentVersionDetailVO.GraphConfigVO.builder()
                                .name((String) graphData.get("name"))
                                .description((String) graphData.get("description"))
                                .startNode((String) graphData.get("startNode"))
                                .endNode((String) graphData.get("endNode"))
                                .nodes(getMap(graphData, "nodes"))
                                .edges(getMap(graphData, "edges"))
                                .conditionalEdges(getMap(graphData, "conditionalEdges"))
                                .build();
            } catch (Exception ex) {
                log.warn(
                        "解析图谱配置失败: versionIdPresent={}, errorType={}, errorMessageLength={}",
                        v.getId() != null,
                        ex.getClass().getSimpleName(),
                        ex.getMessage() == null ? 0 : ex.getMessage().length());
            }
        }
        return AgentVersionDetailVO.builder()
                .id(v.getId())
                .agentId(v.getAgentId())
                .versionNumber(v.getVersionNumber())
                .description(v.getDescription())
                .status(v.getStatus())
                .statusDesc(statusDescription(v.getStatus()))
                .graphConfig(graphVO)
                .canvasConfig(v.getCanvasConfig())
                .createTime(v.getCreateTime())
                .updateTime(v.getUpdateTime())
                .build();
    }

    /** 取图配置中的子 Map，缺失时创建空 Map 并回填。 */
    @SuppressWarnings("unchecked")
    static Map<String, Object> getMap(Map<String, Object> parent, String key) {
        Object value = parent.computeIfAbsent(key, k -> new LinkedHashMap<>());
        return (Map<String, Object>) value;
    }

    private static String statusDescription(Integer code) {
        AgentVersionStatus status = AgentVersionStatus.fromCode(code);
        return status == null ? null : status.getDesc();
    }
}
