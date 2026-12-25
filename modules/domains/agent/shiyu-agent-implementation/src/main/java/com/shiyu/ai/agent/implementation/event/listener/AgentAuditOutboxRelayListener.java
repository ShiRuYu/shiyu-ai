package com.shiyu.ai.agent.implementation.event.listener;

import com.shiyu.ai.common.event.outbox.OutboxRelayedEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 接收并处理 JDBC outbox relay 投递的 Agent 执行 / 审计事件。
 *
 * <p>outbox-enabled=true 时的消费端：relay 把行以 {@link OutboxRelayedEvent} 发到
 * 进程内 Spring 事件总线，这里按行上的 event_type 解析信封后同步分发给
 * {@code AgentEventListener} / {@code AuditEventListener} 的处理逻辑，与进程内直发
 * （监听器异步入口）、Kafka（{@code AgentAuditKafkaConsumer}）两条路径等价；
 * 切换到 outbox 后执行日志与审计落库不再静默丢失。
 *
 * <p>监听器必须是同步的：relay 以"同步派发无人抛错"判定投递成功并标记已发布，
 * 解析或落库失败必须抛回 relay 触发退避重试、耗尽进死信，而不是吞掉后被标记
 * 已发布造成静默丢失。用量事件跳过（governance 的 relay 监听器处理）；既非用量
 * 也非 Agent/Audit 的未知类型同样抛错——本路下没有其他消费者，未知类型静默跳过
 * 等于丢弃，抛错进死信后 payload 保留可人工恢复。
 *
 * <p>幂等：outbox 至少一次投递，审计落库无事件幂等键，relay 在落库成功后标记
 * 已发布失败（租约易主等）时重投可能重复插入审计行；执行事件只记日志，重投只
 * 多一条日志。重复窗口与进程内模式的异步失败丢弃相比更可接受，彻底去重需审计
 * 表加 event_id 唯一键或与 inbox 同事务登记。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "shiyu.infrastructure.event",
        name = "outbox-enabled",
        havingValue = "true")
public class AgentAuditOutboxRelayListener {

    /** 信封同步分发器，解析出的信封经它交给 Agent/Audit 处理逻辑。 */
    private final AgentAuditEventDispatcher dispatcher;

    /**
     * 注入分发器；本监听器只在 outbox-enabled=true 时装配。
     *
     * @param dispatcher Agent/Audit 信封同步分发器
     */
    public AgentAuditOutboxRelayListener(AgentAuditEventDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    /**
     * 接收 relay 投递的 outbox 事件并同步处理：用量事件跳过，Agent/Audit 事件
     * 解析信封后分发，未知类型或处理失败抛错交 relay 重试/死信。
     *
     * @param relayed relay 投递的 outbox 行事件，payload 为信封 JSON
     */
    @EventListener
    public void onOutboxRelayed(OutboxRelayedEvent relayed) {
        if (AgentAuditEventPayload.USAGE_MEASURED_EVENT_TYPE.equals(relayed.eventType())) {
            log.debug(
                    "Skipping usage domain event in agent/audit relay listener: eventId={}",
                    relayed.eventId());
            return;
        }
        if (!AgentAuditEventPayload.isAgentAuditType(relayed.eventType())) {
            throw new IllegalStateException(
                    "No consumer for outbox event: eventId="
                            + relayed.eventId()
                            + ", eventType="
                            + relayed.eventType());
        }
        try {
            DomainEventEnvelope<?> envelope =
                    AgentAuditEventPayload.parse(relayed.payload(), relayed.eventType());
            if (envelope == null) {
                throw new IllegalStateException(
                        "No consumer for outbox event: eventId="
                                + relayed.eventId()
                                + ", eventType="
                                + relayed.eventType());
            }
            dispatcher.dispatch(envelope);
        } catch (RuntimeException failure) {
            log.error(
                    "Outbox agent/audit event handling failed: eventId={}, eventType={},"
                            + " tenantId={}, userId={}, correlationId={}",
                    relayed.eventId(),
                    relayed.eventType(),
                    relayed.tenantId(),
                    relayed.userId(),
                    relayed.correlationId(),
                    failure);
            throw failure;
        }
    }
}
