package com.shiyu.ai.agent.implementation.event.listener;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionFailedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 异步监听 Agent 执行开始、完成与失败事件，仅记录日志，不落库、不改变执行状态。
 * 日志只记标识是否存在及耗时，不输出执行输入输出与错误原文。
 */
@Slf4j
@Component
public class AgentEventListener {

    /**
     * 执行进入运行状态后收到开始事件时记录一条 info 日志。
     *
     * @param event 执行开始事件，含执行标识、Agent 标识与执行输入
     */
    @EventListener
    @Async
    public void onExecutionStarted(AgentExecutionStartedEvent event) {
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
    @EventListener
    @Async
    public void onExecutionCompleted(AgentExecutionCompletedEvent event) {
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
    @EventListener
    @Async
    public void onExecutionFailed(AgentExecutionFailedEvent event) {
        log.warn(
                "Agent 执行失败: agentIdPresent={}, executionIdPresent={}, errorMessageLength={}",
                event.getAgentId() != null,
                event.getExecutionId() != null,
                event.getErrorMessage() == null ? 0 : event.getErrorMessage().length());
    }
}
