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
     * 列出某 Agent 的全部版本并转列表项，不校验 Agent 是否存在，无版本时返回空列表。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @return 版本列表项（含状态描述）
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
     * 按主键读版本并核对所属 Agent，不存在或不属于该 Agent 时返回 null；
     * 图配置解析为结构化视图，解析失败时图视图为空但详情照常返回。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     * @return 版本详情或 null
     */
    @Override
    public AgentVersionDetailVO getVersionDetail(
            ActorContext actor, String agentId, Long versionId) {
        AgentVersionBO v = agentAdminRepository.selectVersionById(actor.tenantId(), versionId);
        if (v == null || !v.getAgentId().equals(agentId)) return null;
        return support.toVersionDetailVO(v);
    }

    /**
     * 新建草稿版本：Agent 不存在或同 Agent 下版本号重复时抛错；带 copyFromVersionId 时
     * 复制源版本的图与画布配置，源版本不存在或属于其他 Agent 时抛错。
     * 事务内落库后失效本租户该 Agent 的运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param request 新版本号、描述与可选复制源版本主键
     * @return 新建的草稿版本列表项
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
     * 仅在 request.description 非空时覆盖版本描述并刷新更新时间，不动状态与图配置，
     * 也不失效运行时缓存；版本不存在或不属于该 Agent 时抛错。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     * @param request 仅 description 生效
     * @return 修改后的版本列表项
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
     * 删除草稿版本并失效运行时缓存；版本不存在或不属于该 Agent 时静默返回，
     * 已发布或已归档版本抛错。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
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
     * 发布草稿版本：非草稿、图配置为空、不是合法 JSON 或图结构校验不通过时抛错；
     * 通过后状态置为已发布，事务内落库并失效运行时缓存。Agent 尚无当前版本时同时激活本版本，
     * 否则新建 Agent 发布后 currentVersion 为空，调试执行与 APP 发布都会失败；已有当前版本时不切换。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void publishVersion(ActorContext actor, String agentId, Long versionId) {
        // 先锁 agent_def 行串行化同 Agent 的发布/归档/激活，再在锁内重读校验；
        // 状态与 currentVersion 的写入再叠加 CAS，任一失败整体回滚。
        agentAdminRepository.lockAgentDefinition(actor.tenantId(), agentId);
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
        if (!agentAdminRepository.transitionVersionStatus(
                actor.tenantId(),
                versionId,
                AgentVersionStatus.DRAFT.getCode(),
                AgentVersionStatus.PUBLISHED.getCode())) {
            throw new IllegalStateException("版本状态已被并发修改，发布失败: " + versionId);
        }
        v.setStatus(AgentVersionStatus.PUBLISHED.getCode());
        v.setUpdateTime(LocalDateTime.now());
        AgentDefBO def = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (def != null
                && (def.getCurrentVersion() == null || def.getCurrentVersion().isBlank())) {
            if (!agentAdminRepository.updateCurrentVersion(
                    actor.tenantId(), agentId, def.getCurrentVersion(), v.getVersionNumber())) {
                throw new IllegalStateException("当前版本已被并发切换，发布失败: " + agentId);
            }
            def.setCurrentVersion(v.getVersionNumber());
            def.setUpdateTime(LocalDateTime.now());
        }
        support.evictAgentCache(actor, agentId);
    }

    /**
     * 归档版本：已归档时抛错；正是 Agent 当前激活版本时抛错，须先切换当前版本。
     * 事务内锁定义行后 CAS 置为已归档，提交后失效运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void archiveVersion(ActorContext actor, String agentId, Long versionId) {
        // 与激活共用 agent_def 行锁：锁内重读 currentVersion 后再 CAS 归档，
        // 不会出现「刚激活的版本被并发归档」。
        agentAdminRepository.lockAgentDefinition(actor.tenantId(), agentId);
        AgentVersionBO v = support.getVersionOrThrow(actor, agentId, versionId);
        if (AgentVersionStatus.ARCHIVED.getCode().equals(v.getStatus()))
            throw new IllegalArgumentException("版本已归档");
        AgentDefBO def = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (def != null && Objects.equals(def.getCurrentVersion(), v.getVersionNumber()))
            throw new IllegalStateException("当前激活版本必须先被替换才能归档");
        if (!agentAdminRepository.transitionVersionStatus(
                actor.tenantId(), versionId, v.getStatus(),
                AgentVersionStatus.ARCHIVED.getCode())) {
            throw new IllegalStateException("版本状态已被并发修改，归档失败: " + versionId);
        }
        v.setStatus(AgentVersionStatus.ARCHIVED.getCode());
        v.setUpdateTime(LocalDateTime.now());
        support.evictAgentCache(actor, agentId);
    }

    /**
     * 激活已发布版本：状态非已发布或图配置结构无效时抛错；把 Agent 定义的 currentVersion
     * 改为该版本号，事务内落库并失效运行时缓存，后续执行即加载此版本。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param versionId 版本主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void activateVersion(ActorContext actor, String agentId, Long versionId) {
        // 先锁 agent_def 行再重读版本状态：并发归档要么已提交（此处读到已归档而拒绝），
        // 要么等本事务提交后在锁内读到新 currentVersion 而拒绝，不产生已归档的激活版本。
        agentAdminRepository.lockAgentDefinition(actor.tenantId(), agentId);
        AgentVersionBO v = support.getVersionOrThrow(actor, agentId, versionId);
        if (!AgentVersionStatus.PUBLISHED.getCode().equals(v.getStatus()))
            throw new IllegalArgumentException("只有已发布版本才能激活");
        if (!AgentGraphConfigValidator.isValidJson(v.getGraphConfig()))
            throw new IllegalArgumentException("Agent Graph 结构无效，不能激活");

        AgentDefBO def = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (def == null) throw new IllegalArgumentException("Agent不存在");
        if (!agentAdminRepository.updateCurrentVersion(
                actor.tenantId(), agentId, def.getCurrentVersion(), v.getVersionNumber())) {
            throw new IllegalStateException("当前版本已被并发切换，激活失败: " + agentId);
        }
        def.setCurrentVersion(v.getVersionNumber());
        def.setUpdateTime(LocalDateTime.now());
        support.evictAgentCache(actor, agentId);
    }

    /**
     * 复制版本即带复制源的新建草稿，直接委托 createVersion，含版本号查重与缓存失效。
     *
     * @param actor 调用方上下文，取其租户限定版本归属
     * @param agentId Agent 业务标识
     * @param request 新版本号、描述与复制源版本主键 copyFromVersionId
     * @return 复制出的草稿版本列表项
     */
    @Override
    public AgentVersionVO copyVersion(ActorContext actor, String agentId, VersionRequest request) {
        return createVersion(actor, agentId, request);
    }
}
