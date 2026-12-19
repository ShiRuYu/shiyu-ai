package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionFailedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.event.publisher.EventPublisher;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.Map;

/**
 * 统一发布执行领域事件，并把执行进度投影到 AI 运行记录。
 *
 * <p>本组件只负责事件构造与运行记录委托，不决定执行状态，也不吞掉发布或投影异常；
 * 调用方仍按原有顺序处理失败、清理和终态判定。
 */
final class AgentExecutionEventCoordinator {
    private final EventPublisher eventPublisher;
    private final AgentRuntimeEventBridge eventBridge;

    /**
     * 创建执行事件协调器。
     *
     * @param eventPublisher 发布执行开始、完成和失败领域事件
     * @param eventBridge 将执行进度写入 AI 运行记录
     */
    AgentExecutionEventCoordinator(
            EventPublisher eventPublisher, AgentRuntimeEventBridge eventBridge) {
        this.eventPublisher = eventPublisher;
        this.eventBridge = eventBridge;
    }

    /**
     * 发布执行开始事件。
     *
     * @param execution 已进入运行状态的执行
     * @param agentId 执行所属 Agent 标识
     * @param input 已绑定操作者信息的执行输入
     */
    void publishStarted(Execution execution, String agentId, Map<String, Object> input) {
        eventPublisher.publish(
                new AgentExecutionStartedEvent(execution.getExecutionId(), agentId, input));
    }

    /**
     * 发布执行完成事件。
     *
     * @param execution 已完成的执行
     * @param agentId 执行所属 Agent 标识
     * @param output 对外公开的执行输出
     */
    void publishCompleted(Execution execution, String agentId, Map<String, Object> output) {
        eventPublisher.publish(
                new AgentExecutionCompletedEvent(
                        execution.getExecutionId(),
                        agentId,
                        output,
                        execution.getDurationMs()));
    }

    /**
     * 发布执行失败事件，错误信息只暴露稳定的公开失败代码。
     *
     * @param execution 已失败的执行
     * @param agentId 执行所属 Agent 标识
     */
    void publishFailed(Execution execution, String agentId) {
        eventPublisher.publish(
                new AgentExecutionFailedEvent(
                        execution.getExecutionId(),
                        agentId,
                        AgentRuntimeImpl.publicFailureCode()));
    }

    /**
     * 为执行创建并启动 AI 运行记录。
     *
     * @param execution 已进入运行状态的执行
     * @param input 已绑定操作者信息的执行输入
     * @return 创建的运行记录；未启用运行记录或缺少归属信息时返回 {@code null}
     */
    AiRun startRun(Execution execution, Map<String, Object> input) {
        return eventBridge.start(execution, input);
    }

    /**
     * 按执行终态结束 AI 运行记录。
     *
     * @param run 待结束的运行记录，可为空
     * @param execution 已到达终态的执行
     * @return 结束后的运行记录；未启用运行记录时返回 {@code null}
     */
    AiRun finishRun(AiRun run, Execution execution) {
        return eventBridge.finish(run, execution);
    }

    /**
     * 向 AI 运行记录追加一条进度事件。
     *
     * @param run 目标运行记录，可为空
     * @param type 运行事件类型
     * @param payload 已序列化的事件载荷
     * @return 追加后的事件序号；未启用运行记录时返回 0
     */
    long append(AiRun run, AiRunEventType type, String payload) {
        return eventBridge.append(run, type, payload);
    }

    /**
     * 查询 AI 运行记录当前最后一条事件的序号。
     *
     * @param run 目标运行记录，可为空
     * @return 最后事件序号；未启用运行记录时返回 0
     */
    long lastSequence(AiRun run) {
        return eventBridge.lastSequence(run);
    }

    /**
     * 查询执行关联的 AI 运行记录。
     *
     * @param actor 当前操作者上下文
     * @param executionId 执行标识
     * @return 关联的运行记录；不存在或未启用运行记录时返回 {@code null}
     */
    AiRun executionRun(ActorContext actor, String executionId) {
        return eventBridge.executionRun(actor, executionId);
    }
}
