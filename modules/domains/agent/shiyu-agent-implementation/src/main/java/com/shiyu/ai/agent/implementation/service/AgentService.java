package com.shiyu.ai.agent.implementation.service;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * Agent 运行时注册表：把 Agent 定义放入按租户与用户隔离的缓存供执行时取用，
 * 并承担注销、切换当前版本与运行时缓存失效。定义本身的增删改见 AgentAdminService。
 */
public interface AgentService {

    /**
     * 把定义注册到调用方租户与用户维度的运行时缓存，同 agentId 覆盖旧值；不写数据库。
     */
    void registerAgent(ActorContext actor, AgentDefinition agentDefinition);

    /**
     * 把定义注册为系统级 Agent，作为各租户无自有定义时的回退；不写数据库。
     *
     * @param agentDefinition 系统 Agent 定义，agentId 不能为空白
     */
    void registerSystemAgent(AgentDefinition agentDefinition);

    /**
     * 取 Agent 定义：先查租户用户缓存，未命中时从数据库加载当前版本并回填，仍无则回退系统定义。
     */
    AgentDefinition getAgent(ActorContext actor, String agentId);

    /**
     * 注销 Agent：软删除租户内定义并清理运行时缓存；缓存与库中都不存在时返回 false。
     */
    boolean unregisterAgent(ActorContext actor, String agentId);

    /**
     * 把 Agent 当前版本切到指定的已发布版本并失效运行时缓存；版本不存在、未发布或图配置无效时返回 false。
     */
    boolean switchVersion(ActorContext actor, String agentId, String version);

    /**
     * 列出调用方租户与用户维度缓存中已注册的 Agent 定义，不触发数据库加载。
     */
    List<AgentDefinition> listAgents(ActorContext actor);

    /**
     * 清除所有租户、所有用户及系统维度下该 agentId 的运行时缓存条目。
     */
    void evictRuntimeCache(String agentId);

    /**
     * 清除本租户所有用户维度下该 agentId 的运行时缓存，保留其他租户与系统定义；
     * 事务内调用时在事务完成后再次清除，防止并发读回填旧定义。
     */
    void evictRuntimeCache(ActorContext actor, String agentId);
}
