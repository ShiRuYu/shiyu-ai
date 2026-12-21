package com.shiyu.ai.agent.implementation.service.impl;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.implementation.cache.AgentCacheManager;
import com.shiyu.ai.agent.implementation.cache.AgentLoader;
import com.shiyu.ai.agent.implementation.domain.enums.AgentVersionStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.graph.AgentGraphConfigValidator;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.common.foundation.tx.TransactionContext;
import com.shiyu.ai.common.foundation.tx.TransactionHook;
import com.shiyu.ai.common.foundation.tx.TransactionHookExecutor;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.time.LocalDateTime;

/**
 * AgentService 实现：注册与取用走按租户、用户隔离的 Caffeine 运行时缓存，
 * 注销与切换版本落库并失效缓存；注册只写缓存不写库。
 */
@Slf4j
@Service
public class AgentServiceImpl implements AgentService {

    /**
     * 运行时缓存管理器，键含租户与用户，另有系统级条目作回退。
     */
    private final AgentCacheManager cacheManager;
    /**
     * 缓存未命中时从数据库加载 Agent 当前版本定义的加载器。
     */
    private final AgentLoader agentLoader;
    /**
     * Agent 定义仓储，注销与切换版本时读写定义与版本。
     */
    private final AgentAdminRepository agentAdminRepository;

    /**
     * 注入缓存管理器、数据库加载器与定义仓储。
     *
     * @param cacheManager 运行时缓存管理器
     * @param agentLoader 缓存未命中时的数据库加载器
     * @param agentAdminRepository Agent 定义与版本仓储
     */
    public AgentServiceImpl(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentAdminRepository agentAdminRepository) {
        this.cacheManager = cacheManager;
        this.agentLoader = agentLoader;
        this.agentAdminRepository = agentAdminRepository;
    }

    /**
     * 把定义写入调用方租户与用户维度的缓存，同 agentId 覆盖旧值且清除系统回退标记；
     * 定义为空或 agentId 为空白时抛错。不写数据库。
     *
     * @param actor 调用方上下文，决定缓存键中的租户与用户
     * @param agentDefinition 待注册的 Agent 定义
     */
    @Override
    public void registerAgent(ActorContext actor, AgentDefinition agentDefinition) {
        if (agentDefinition == null) {
            throw new IllegalArgumentException("AgentDefinition 不能为空");
        }
        String agentId = agentDefinition.getAgentId();
        if (agentId == null || agentId.trim().isEmpty()) {
            throw new IllegalArgumentException("AgentId 不能为空");
        }
        log.info(
                "注册 Agent：agentIdPresent={}, namePresent={}",
                agentId != null,
                agentDefinition.getName() != null);
        cacheManager.put(actor, agentId, agentDefinition);
        log.info("Agent 注册成功（缓存）：agentIdPresent={}", agentId != null);
    }

    /**
     * 把定义写入系统级缓存键，作为各租户无自有定义时的回退；定义或 agentId 为空时抛错。
     *
     * @param agentDefinition 系统 Agent 定义
     */
    @Override
    public void registerSystemAgent(AgentDefinition agentDefinition) {
        if (agentDefinition == null
                || agentDefinition.getAgentId() == null
                || agentDefinition.getAgentId().isBlank()) {
            throw new IllegalArgumentException("AgentDefinition 和 AgentId 不能为空");
        }
        cacheManager.putSystem(agentDefinition);
    }

    /**
     * 取 Agent 定义：agentId 为空白时抛错；先查租户用户缓存，未命中时经加载器读库并回填，
     * 库中无该租户定义时回退系统定义，仍无则返回 null。
     *
     * @param actor 调用方上下文，决定缓存键与读库的租户范围
     * @param agentId Agent 业务标识
     * @return Agent 定义；租户与系统维度都无时为 null
     */
    @Override
    public AgentDefinition getAgent(ActorContext actor, String agentId) {
        if (agentId == null || agentId.trim().isEmpty()) {
            throw new IllegalArgumentException("AgentId 不能为空");
        }
        return cacheManager.getOrLoad(actor, agentId, agentLoader);
    }

    /**
     * 注销 Agent：agentId 为空白时抛错；本租户缓存与库中定义都不存在时返回 false，
     * 否则事务内软删除库中定义并清除本租户所有用户的运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定注销范围
     * @param agentId Agent 业务标识
     * @return 是否确有缓存或定义被注销
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean unregisterAgent(ActorContext actor, String agentId) {
        if (agentId == null || agentId.trim().isEmpty()) {
            throw new IllegalArgumentException("AgentId 不能为空");
        }
        boolean cachedInTenant = cacheManager.containsKey(actor, agentId);
        AgentDefBO stored = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (!cachedInTenant && stored == null) {
            return false;
        }
        if (stored != null) {
            agentAdminRepository.deleteByAgentId(actor.tenantId(), agentId);
        }
        evictRuntimeCache(actor, agentId);
        log.info("Agent 已注销（DB 软删除 + 缓存清理）：agentIdPresent={}", agentId != null);
        return true;
    }

    /**
     * 切换 Agent 当前版本：agentId 或 version 为空白、Agent 不存在、目标版本不存在、
     * 未发布或图配置不是有效结构时返回 false 且不改库；成功时事务内更新 currentVersion
     * 并失效本租户运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定切换范围
     * @param agentId Agent 业务标识
     * @param version 目标版本号，须为已发布版本
     * @return 是否切换成功
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean switchVersion(ActorContext actor, String agentId, String version) {
        log.info(
                "切换 Agent 版本：agentIdPresent={}, targetVersionPresent={}",
                agentId != null,
                version != null);
        if (agentId == null || agentId.isBlank() || version == null || version.isBlank()) {
            return false;
        }
        // 与版本发布/归档/激活共用 agent_def 行锁，锁内重读后再 CAS 切换，
        // 避免把 currentVersion 切到刚被并发归档的版本。
        agentAdminRepository.lockAgentDefinition(actor.tenantId(), agentId);
        AgentDefBO definition = agentAdminRepository.selectByAgentId(actor.tenantId(), agentId);
        if (definition == null) {
            log.warn("Agent 不存在，切换失败：agentId={}", agentId);
            return false;
        }
        AgentVersionBO target = agentAdminRepository.selectVersionByAgentIdAndNumber(
                actor.tenantId(), agentId, version);
        if (target == null
                || !AgentVersionStatus.PUBLISHED.getCode().equals(target.getStatus())
                || !AgentGraphConfigValidator.isValidJson(target.getGraphConfig())) {
            log.warn(
                    "版本切换失败，版本不存在或未发布：agentId={}, version={}",
                    agentId,
                    version);
            return false;
        }
        if (!agentAdminRepository.updateCurrentVersion(
                actor.tenantId(), agentId, definition.getCurrentVersion(), version)) {
            log.warn("版本切换失败，当前版本已被并发切换：agentId={}, version={}", agentId, version);
            return false;
        }
        definition.setCurrentVersion(version);
        definition.setUpdateTime(LocalDateTime.now());
        evictRuntimeCache(actor, agentId);
        log.info("版本切换成功：agentIdPresent={}, versionPresent={}", agentId != null, version != null);
        return true;
    }

    /**
     * 列出调用方租户与用户维度缓存中已有的 Agent 定义，不读库、不触发加载。
     *
     * @param actor 调用方上下文，决定要列出的缓存维度
     * @return 已缓存的 Agent 定义列表
     */
    @Override
    public List<AgentDefinition> listAgents(ActorContext actor) {
        List<AgentDefinition> agents = cacheManager.listAll(actor);
        log.debug("已注册 Agent 数量：{}", agents.size());
        return agents;
    }

    /**
     * 清除所有租户、所有用户及系统维度下该 agentId 的缓存条目与系统回退标记。
     *
     * @param agentId Agent 业务标识
     */
    @Override
    public void evictRuntimeCache(String agentId) {
        evictAfterCommit(() -> cacheManager.evict(agentId));
        log.info("运行时缓存已清除: agentIdPresent={}", agentId != null);
    }

    /**
     * 清除本租户所有用户维度下该 agentId 的缓存。处于事务中时只注册提交后回调，
     * 不在提交前失效：否则并发读会把未提交前的旧定义重新载入缓存，
     * 失效被抵消直至过期；回滚时缓存保持原样（仍与库中一致）。无事务时立即清除。
     *
     * @param actor 调用方上下文，取其租户限定清除范围
     * @param agentId Agent 业务标识
     */
    @Override
    public void evictRuntimeCache(ActorContext actor, String agentId) {
        evictAfterCommit(() -> cacheManager.evictTenant(actor.tenantId(), agentId));
    }

    /** 事务内延到提交后失效缓存；无活动事务时立即执行。 */
    private static void evictAfterCommit(Runnable eviction) {
        if (TransactionContext.isTransactionActive()
                && TransactionContext.isSynchronizationActive()) {
            TransactionHookExecutor.register(new TransactionHook() {
                @Override
                public void afterCommit() {
                    eviction.run();
                }
            });
        } else {
            eviction.run();
        }
    }

}
