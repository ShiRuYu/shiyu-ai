package com.shiyu.ai.agent.implementation.event.listener;

import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionFailedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 异步监听 Agent 执行开始、完成与失败事件信封，仅记录日志，不落库、不改变执行状态。
 * 日志只记标识是否存在及耗时，不输出执行输入输出与错误原文。
 *
 * <p>信封经统一 {@code DomainEventPublisher} 投递，进程内直发时以 Spring 事件到达。
 * 参数用通配信封再按事件本体类型分发：信封泛型在运行时擦除，声明
 * {@code DomainEventEnvelope<具体事件>} 无法靠 Spring 的泛型匹配精确分发，
 * 且会与总线上的其他领域事件信封互相串扰。
 */
@Slf4j
@Component
public class AgentEventListener {

    /**
     * 收到领域事件信封时按事件本体分发到开始、完成、失败的日志记录，非执行事件忽略。
     *
     * @param envelope 领域事件信封，含租户、用户与事件本体
     */
    @EventListener
    @Async
    public void onDomainEvent(DomainEventEnvelope<?> envelope) {
        switch (envelope.event()) {
            case AgentExecutionStartedEvent event -> onExecutionStarted(event);
            case AgentExecutionCompletedEvent event -> onExecutionCompleted(event);
            case AgentExecutionFailedEvent event -> onExecutionFailed(event);
            default -> {
                // 非 Agent 执行事件（如审计、用量）与本监听器无关，忽略。
            }
        }
    }

    /**
     * 执行进入运行状态后收到开始事件时记录一条 info 日志。
     *
     * @param event 执行开始事件，含执行标识、Agent 标识与执行输入
     */
    private void onExecutionStarted(AgentExecutionStartedEvent event) {
        log.info(
                "Agent 执行开始: agentIdPresent={}, executionIdPresent={}",
                event.getAgentId() != null,
                event.getExecutionId() != null);
    }

    /**
     * 执行成功完成后收到完成事件时记录 info 日志，含执行总耗时毫秒数。
     *
     * @param event 执行完成事件，含执行标识、Agent 标识、输出与耗时
     */
    private void onExecutionCompleted(AgentExecutionCompletedEvent event) {
        log.info(
                "Agent 执行完成: agentIdPresent={}, executionIdPresent={}, duration={}ms",
                event.getAgentId() != null,
                event.getExecutionId() != null,
                event.getDurationMs());
    }

    /**
     * 执行失败后收到失败事件时记录 warn 日志，只记错误信息长度不记原文。
     *
     * @param event 执行失败事件，含执行标识、Agent 标识与公开失败代码
     */
    private void onExecutionFailed(AgentExecutionFailedEvent event) {
        log.warn(
                "Agent 执行失败: agentId={}, executionId={}, errorMessage={}",
                event.getAgentId(),
                event.getExecutionId(),
                event.getErrorMessage());
    }
}
