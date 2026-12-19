package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.agent.implementation.domain.enums.AgentVersionStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.graph.AgentGraphConfigValidator;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.request.GraphConfigRequest;
import com.shiyu.ai.agent.implementation.request.VersionRequest;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.agent.implementation.service.AgentVersionService;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * Agent 版本生命周期服务实现：版本 CRUD 与发布、归档、激活、复制。
 *
 * <p>图配置与画布编辑由 {@link AgentGraphEditServiceImpl} 承担，两者共享 {@link AgentVersionSupport}。
 */
@Service
public class AgentVersionServiceImpl implements AgentVersionService {

    private final AgentAdminRepository agentAdminRepository;
    private final AgentVersionSupport support;

    /**
     * 创建版本生命周期服务。
     *
     * @param agentAdminRepository Agent 定义与版本仓储。
     * @param agentService Agent 服务，用于版本变更后失效运行时缓存。
     */
    public AgentVersionServiceImpl(
            AgentAdminRepository agentAdminRepository, AgentService agentService) {
        this.agentAdminRepository = agentAdminRepository;
        this.support = new AgentVersionSupport(agentAdminRepository, agentService);
    }

    // ======================== 版本基础 CRUD ========================

    /**
     * 查询 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<AgentVersionVO> getVersions(ActorContext actor, String agentId) {
        List<AgentVersionBO> versions =
                agentAdminRepository.selectVersionsByAgentId(actor.tenantId(), agentId);
        return versions.stream()
                .map(support::toVersionVO)
                .collect(java.util.stream.Collectors.toList());
    }

    /**
     * 查询 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    @Override
    public AgentVersionDetailVO getVersionDetail(
            ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId)) return null;
        return support.toVersionDetailVO(v);
    }

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AgentVersionVO createVersion(
            ActorContext actor, String agentId, VersionRequest request) {
        AgentDefBO def = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (def == null) throw new IllegalArgumentException("Agent不存在: " + agentId);

        AgentVersionBO existing =
                agentAdminRepository.selectVersionByAgentIdAndNumber(
                        actor.tenantId(), agentId, request.getVersionNumber());
        if (existing != null)
            throw new IllegalArgumentException("版本号已存在: " + request.getVersionNumber());

        AgentVersionBO version = new AgentVersionBO();
        version.setAgentId(agentId);
        version.setVersionNumber(request.getVersionNumber());
        version.setDescription(request.getDescription());
        version.setStatus(AgentVersionStatus.DRAFT.getCode());

        if (request.getCopyFromVersionId() != null) {
            AgentVersionBO source =
                    agentAdminRepository.selectVersionById(
                            actor.tenantId(), request.getCopyFromVersionId());
            if (source == null || !agentId.equals(source.getAgentId())) {
                throw new IllegalArgumentException("源版本不存在或不属于当前 Agent");
            }
            version.setGraphConfig(source.getGraphConfig());
            version.setCanvasConfig(source.getCanvasConfig());
        }

        agentAdminRepository.createVersion(actor.tenantId(), version);
        support.evictAgentCache(actor, agentId);
        return support.toVersionVO(version);
    }

    /**
     * 更新或设置 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    @Override
    public AgentVersionVO updateVersion(
            ActorContext actor, String agentId, Long versionId, VersionRequest request) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId))
            throw new IllegalArgumentException("版本不存在: " + versionId);
        if (request.getDescription() != null) v.setDescription(request.getDescription());
        v.setUpdateTime(LocalDateTime.now());
        agentAdminRepository.updateVersion(actor.tenantId(), v);
        return support.toVersionVO(v);
    }

    /**
     * 删除或移除 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     */
    @Override
    public void deleteVersion(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId)) return;
        if (!AgentVersionStatus.DRAFT.getCode().equals(v.getStatus())) {
            throw new IllegalStateException("只有草稿版本可以删除，已发布版本请先归档");
        }
        agentAdminRepository.deleteVersionById(actor.tenantId(), versionId);
        support.evictAgentCache(actor, agentId);
    }

    // ======================== 版本生命周期 ========================

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void publishVersion(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = support.getVersionOrThrow(actor, agentId, versionId);
        if (!AgentVersionStatus.DRAFT.getCode().equals(v.getStatus()))
            throw new IllegalArgumentException("只有草稿状态才能发布");
        if (v.getGraphConfig() == null || v.getGraphConfig().isBlank())
            throw new IllegalArgumentException("发布 Agent 版本前必须配置 Graph");
        GraphConfigRequest graphConfig;
        try {
            graphConfig = JSONUtils.parseObject(
                    v.getGraphConfig(),
                    new tools.jackson.core.type.TypeReference<GraphConfigRequest>() {});
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Agent Graph 配置不是有效 JSON", exception);
        }
        if (!AgentGraphConfigValidator.validate(graphConfig).isValid())
            throw new IllegalArgumentException("Agent Graph 结构无效，不能发布");
        v.setStatus(AgentVersionStatus.PUBLISHED.getCode());
        v.setUpdateTime(LocalDateTime.now());
        agentAdminRepository.updateVersion(actor.tenantId(), v);
        support.evictAgentCache(actor, agentId);
    }

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     */
    @Override
    public void archiveVersion(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = support.getVersionOrThrow(actor, agentId, versionId);
        if (AgentVersionStatus.ARCHIVED.getCode().equals(v.getStatus()))
            throw new IllegalArgumentException("版本已归档");
        AgentDefBO def = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (def != null && Objects.equals(def.getCurrentVersion(), v.getVersionNumber()))
            throw new IllegalStateException("当前激活版本必须先被替换才能归档");
        v.setStatus(AgentVersionStatus.ARCHIVED.getCode());
        v.setUpdateTime(LocalDateTime.now());
        agentAdminRepository.updateVersion(actor.tenantId(), v);
        support.evictAgentCache(actor, agentId);
    }

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void activateVersion(ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = support.getVersionOrThrow(actor, agentId, versionId);
        if (!AgentVersionStatus.PUBLISHED.getCode().equals(v.getStatus()))
            throw new IllegalArgumentException("只有已发布版本才能激活");
        if (!AgentGraphConfigValidator.isValidJson(v.getGraphConfig()))
            throw new IllegalArgumentException("Agent Graph 结构无效，不能激活");

        AgentDefBO def = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (def == null) throw new IllegalArgumentException("Agent不存在");
        def.setCurrentVersion(v.getVersionNumber());
        def.setUpdateTime(LocalDateTime.now());
        agentAdminRepository.update(actor.tenantId(), def);
        support.evictAgentCache(actor, agentId);
    }

    /**
     * 执行 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    @Override
    public AgentVersionVO copyVersion(ActorContext actor, String agentId, VersionRequest request) {
        return createVersion(actor, agentId, request);
    }
}
