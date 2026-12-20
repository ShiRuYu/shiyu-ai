package com.shiyu.ai.agent.implementation.runtime.config;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryAiAppRepository;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryAiRunRepository;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryToolApprovalRepository;
import com.shiyu.ai.agent.implementation.runtime.port.AiAppRepository;
import com.shiyu.ai.agent.implementation.runtime.port.ToolApprovalRepository;
import com.shiyu.ai.agent.implementation.runtime.service.AiRuntimeService;
import com.shiyu.ai.agent.implementation.runtime.service.ToolApprovalService;
import com.shiyu.ai.agent.implementation.runtime.service.ToolExecutionPipeline;

import com.shiyu.ai.agent.contract.runtime.*;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 运行时仓储与工具执行管线的兜底装配：仅当容器中没有同类型 Bean 时才注册内存实现
 * 或默认管线，因此持久化实现存在时不会被覆盖；内存仓储数据不落盘，重启即丢失。
 */
@Configuration
public class RuntimeAutoConfiguration {
    /**
     * 无 AiRunRepository Bean 时注册内存版 AI 运行记录仓储。
     *
     * @return 内存运行记录仓储，数据不落盘
     */
    @Bean
    @ConditionalOnMissingBean(AiRunRepository.class)
    public AiRunRepository inMemoryAiRunRepository() {
        return new InMemoryAiRunRepository();
    }

    /**
     * 无 AiAppRepository Bean 时注册内存版 AI 应用及版本仓储。
     *
     * @return 内存应用仓储，数据不落盘
     */
    @Bean
    @ConditionalOnMissingBean(AiAppRepository.class)
    public AiAppRepository inMemoryAiAppRepository() {
        return new InMemoryAiAppRepository();
    }

    /**
     * 无 ToolApprovalRepository Bean 时注册内存版工具审批仓储。
     *
     * @return 内存审批仓储，数据不落盘
     */
    @Bean
    @ConditionalOnMissingBean(ToolApprovalRepository.class)
    public ToolApprovalRepository inMemoryToolApprovalRepository() {
        return new InMemoryToolApprovalRepository();
    }

    /**
     * 无 ToolExecutionPipeline Bean 时以运行服务与审批服务组装默认工具执行管线：
     * 高风险工具先走审批，执行事件写入 AI 运行记录。
     *
     * @param runtime AI 运行服务，追加 Run 事件并按标识查 Run
     * @param approvals 工具审批服务，负责高风险工具的申请与认领
     * @return 默认工具执行管线
     */
    @Bean
    @ConditionalOnMissingBean(ToolExecutionPipeline.class)
    public ToolExecutionPipeline toolExecutionPipeline(
            AiRuntimeService runtime, ToolApprovalService approvals) {
        return new ToolExecutionPipeline(runtime, approvals);
    }
}
