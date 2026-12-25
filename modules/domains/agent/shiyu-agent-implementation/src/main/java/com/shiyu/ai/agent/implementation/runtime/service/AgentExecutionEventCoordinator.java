package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionFailedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.Map;

/**
 * 统一发布执行领域事件，并把执行进度投影到 AI 运行记录。
 *
 * <p>执行事件经 common-event 的 {@link DomainEventPublisher} 以信封发布：租户与用户取自
 * 操作者，关联 ID 用执行标识串联同一次执行的开始、完成与失败；默认进程内直发，
 * 由 {@code AgentEventListener} 异步记录日志。本组件只负责事件构造与运行记录委托，
 * 不决定执行状态，也不吞掉发布或投影异常；调用方仍按原有顺序处理失败、清理和终态判定。
 */
@Slf4j
final class AgentExecutionEventCoordinator {
    private final DomainEventPublisher eventPublisher;
    private final AgentRuntimeEventBridge eventBridge;

    /**
     * 创建执行事件协调器。
     *
     * @param eventPublisher 统一领域事件发布器，发布执行开始、完成和失败事件信封
     * @param eventBridge 将执行进度写入 AI 运行记录
     */
    AgentExecutionEventCoordinator(
            DomainEventPublisher eventPublisher, AgentRuntimeEventBridge eventBridge) {
        this.eventPublisher = eventPublisher;
        this.eventBridge = eventBridge;
    }

    /**
     * 发布执行开始事件。
     *
     * @param actor 发起执行的操作者，信封租户与用户取自此处
     * @param execution 已进入运行状态的执行
     * @param agentId 执行所属 Agent 标识
     * @param input 已绑定操作者信息的执行输入
     */
    void publishStarted(
            ActorContext actor, Execution execution, String agentId, Map<String, Object> input) {
        publish(
                actor,
                execution,
                new AgentExecutionStartedEvent(execution.getExecutionId(), agentId, input));
    }

    /**
     * 发布执行完成事件。
     *
     * @param actor 发起执行的操作者，信封租户与用户取自此处
     * @param execution 已完成的执行
     * @param agentId 执行所属 Agent 标识
     * @param output 对外公开的执行输出
     */
    void publishCompleted(
            ActorContext actor, Execution execution, String agentId, Map<String, Object> output) {
        publish(
                actor,
                execution,
                new AgentExecutionCompletedEvent(
                        execution.getExecutionId(),
                        agentId,
                        output,
                        execution.getDurationMs()));
    }

    /**
     * 发布执行失败事件，错误信息只暴露稳定的公开失败代码。
     *
     * @param actor 发起执行的操作者，信封租户与用户取自此处
     * @param execution 已失败的执行
     * @param agentId 执行所属 Agent 标识
     */
    void publishFailed(ActorContext actor, Execution execution, String agentId) {
        publish(
                actor,
                execution,
                new AgentExecutionFailedEvent(
                        execution.getExecutionId(),
                        agentId,
                        AgentRuntimeImpl.publicFailureCode()));
    }

    /**
     * 组装信封并在操作者租户作用域内发布：outbox 实现要求信封租户与当前作用域一致，
     * 进程内直发不校验作用域，两种投递下行为一致。发布异常原样上抛。
     */
    private void publish(ActorContext actor, Execution execution, DomainEvent event) {
        DomainEventEnvelope<DomainEvent> envelope =
                new DomainEventEnvelope<>(
                        actor.tenantId(),
                        actor.userId(),
                        new CorrelationId(execution.getExecutionId()),
                        Instant.now(),
                        event);
        log.debug("发布事件: type={}, eventId={}", envelope.eventType(), envelope.eventId());
        TenantScope.withTenant(
                actor.tenantId(),
                () -> {
                    eventPublisher.publish(envelope);
                    return null;
                });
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
