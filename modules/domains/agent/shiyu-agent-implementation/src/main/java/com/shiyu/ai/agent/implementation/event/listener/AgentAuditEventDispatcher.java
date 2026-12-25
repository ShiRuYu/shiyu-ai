package com.shiyu.ai.agent.implementation.event.listener;

import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.springframework.stereotype.Component;

/**
 * 把解析回的 Agent 执行 / 审计信封同步分发给两个监听器的处理逻辑。
 *
 * <p>进程内直发不经这里：信封以 Spring 事件直接到达监听器的异步入口。JDBC outbox
 * 与 Kafka 模式下信封先落行 / 进主题，再由 relay 监听器与 Kafka 消费端解析 JSON 后
 * 经本分发器同步处理——处理失败同步抛回调用方触发重试，不会像异步入口那样被吞掉，
 * 也不会与进程内入口重复处理同一事件（三种模式同一时刻只有一个发布实现装配）。
 */
@Component
public class AgentAuditEventDispatcher {

    /** Agent 执行事件监听器，同步记录执行日志。 */
    private final AgentEventListener agentEventListener;

    /** 审计事件监听器，同步落库审计日志。 */
    private final AuditEventListener auditEventListener;

    /**
     * 创建分发器。
     *
     * @param agentEventListener Agent 执行事件监听器
     * @param auditEventListener 审计事件监听器
     */
    public AgentAuditEventDispatcher(
            AgentEventListener agentEventListener, AuditEventListener auditEventListener) {
        this.agentEventListener = agentEventListener;
        this.auditEventListener = auditEventListener;
    }

    /**
     * 同步分发信封：两个监听器各自按事件本体过滤，执行事件记日志、审计事件落库；
     * 任一处理失败原样抛出。
     *
     * @param envelope 已解析的 Agent 执行 / 审计事件信封
     */
    void dispatch(DomainEventEnvelope<?> envelope) {
        agentEventListener.handle(envelope);
        auditEventListener.handle(envelope);
    }
}
