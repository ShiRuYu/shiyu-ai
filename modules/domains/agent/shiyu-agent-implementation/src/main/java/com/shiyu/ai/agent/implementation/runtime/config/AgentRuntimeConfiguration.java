package com.shiyu.ai.agent.implementation.runtime.config;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.runtime.service.AgentRuntimeImpl;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;

import com.shiyu.ai.agent.contract.node.DefaultNodeExecutionPolicy;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;
import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.implementation.cache.AgentCacheManager;
import com.shiyu.ai.agent.implementation.cache.AgentLoader;
import com.shiyu.ai.agent.implementation.event.publisher.EventPublisher;
import com.shiyu.ai.agent.implementation.port.repository.AgentCheckpointRepository;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Agent 运行时装配配置：提供节点与图执行共用的重试/超时策略单例，并把 Agent 缓存与加载、
 * 执行状态与检查点持久化、事件发布、AI 运行记录和工具审批组装为 AgentRuntime。
 */
@Configuration
public class AgentRuntimeConfiguration {

    /**
     * 节点与图执行共用的重试/超时策略单例，节点工厂与图执行器注入同一实例。
     *
     * @return 共享的重试/超时策略
     */
    @Bean
    public NodeExecutionPolicy nodeExecutionPolicy() {
        return DefaultNodeExecutionPolicy.shared();
    }

    /**
     * 装配带有持久化执行状态、检查点和工具审批能力的 Agent 运行时。
     *
     * @param cacheManager 按租户缓存 Agent 定义
     * @param agentLoader 从数据库加载已发布 Agent 版本
     * @param executionRepository 持久化执行状态
     * @param checkpointRepository 持久化图检查点
     * @param eventPublisher 发布执行生命周期事件
     * @param runtime 记录 AI 运行事件与用量
     * @param approvals 管理高风险工具审批
     * @param executionPolicy 节点与图共用的重试/超时策略
     * @param pausedRetention 暂停实例内存保留时长，过期只丢副本、恢复走查库
     * @param pausedRetentionMax 保留区容量上限，超限淘汰最久未用的副本
     * @return 已连接上述依赖的 Agent 运行时
     */
    @Bean
    public AgentRuntime agentRuntime(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentCheckpointRepository checkpointRepository,
            EventPublisher eventPublisher,
            AiRuntimeService runtime,
            com.shiyu.ai.agent.implementation.runtime.service.ToolApprovalService approvals,
            NodeExecutionPolicy executionPolicy,
            @Value("${shiyu.agent.execution.paused-retention:30m}")
                    java.time.Duration pausedRetention,
            @Value("${shiyu.agent.execution.paused-retention-max:1000}")
                    long pausedRetentionMax) {
        return new AgentRuntimeImpl(
                cacheManager,
                agentLoader,
                executionRepository,
                checkpointRepository,
                eventPublisher,
                runtime,
                approvals,
                executionPolicy,
                pausedRetention,
                pausedRetentionMax);
    }
}
