package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.agent.contract.ExecutionHistoryService;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 执行历史记录实现：执行开始时插入一条运行中记录并返回生成的执行标识，
 * 结束时回填输出、终态、错误信息与耗时。
 */
@Slf4j
@Service
public class ExecutionHistoryServiceImpl implements ExecutionHistoryService {

    /**
     * Agent 执行记录仓储，开始时插入、结束时按执行标识更新。
     */
    private final AgentExecutionRepository agentExecutionRepository;

    /**
     * 注入执行记录仓储。
     *
     * @param agentExecutionRepository Agent 执行记录仓储
     */
    public ExecutionHistoryServiceImpl(AgentExecutionRepository agentExecutionRepository) {
        this.agentExecutionRepository = agentExecutionRepository;
    }

    /**
     * 插入一条运行中（RUNNING）的执行记录：执行标识为去连字符的 UUID，租户与用户取自 actor，
     * 开始与创建时间取当前时刻。
     *
     * @param actor 调用方上下文，提供租户与用户标识
     * @param agentId 执行的 Agent 业务标识
     * @param version 执行所用的 Agent 版本号
     * @param sessionId 会话标识
     * @param nodeId 起始或当前节点标识
     * @param nodeType 节点类型
     * @param inputData 执行输入原文
     * @return 生成的执行标识，后续 completeExecution 以它定位记录
     */
    @Override
    public String startExecution(
            ActorContext actor,
            String agentId,
            String version,
            String sessionId,
            String nodeId,
            String nodeType,
            String inputData) {
        String executionId = Ids.compact();
        AgentExecutionBO exec = new AgentExecutionBO();
        exec.setExecutionId(executionId);
        exec.setAgentId(agentId);
        exec.setVersion(version);
        exec.setUserId(actor.userId().value());
        exec.setTenantId(actor.tenantId().value());
        exec.setSessionId(sessionId);
        exec.setNodeId(nodeId);
        exec.setNodeType(nodeType);
        exec.setInputData(inputData);
        exec.setStatus(
                com.shiyu.ai.agent.implementation.domain.enums.AgentExecutionStatus.RUNNING
                        .getCode());
        exec.setStartTime(LocalDateTime.now());
        exec.setCreateTime(LocalDateTime.now());
        agentExecutionRepository.insert(actor.tenantId(), exec);
        return executionId;
    }

    /**
     * 回填执行结果：按租户与执行标识定位记录，不存在时抛错；写入输出、状态与错误信息，
     * 结束时间取当前时刻，耗时为结束减开始的毫秒数。
     *
     * @param actor 调用方上下文，取其租户限定记录范围
     * @param executionId startExecution 返回的执行标识
     * @param outputData 执行输出原文，失败时可为空
     * @param status 终态状态码，由调用方按执行结果给出
     * @param errorMessage 失败原因，成功时为空
     */
    @Override
    public void completeExecution(
            ActorContext actor,
            String executionId,
            String outputData,
            Integer status,
            String errorMessage) {
        AgentExecutionBO exec =
                agentExecutionRepository.selectByExecutionId(actor.tenantId(), executionId);
        if (exec == null) {
            throw new IllegalStateException("执行记录不存在: " + executionId);
        }
        exec.setOutputData(outputData);
        exec.setStatus(status);
        exec.setErrorMessage(errorMessage);
        exec.setEndTime(LocalDateTime.now());
        exec.setDurationMs(
                java.time.Duration.between(exec.getStartTime(), exec.getEndTime()).toMillis());
        agentExecutionRepository.update(actor.tenantId(), exec);
    }
}
