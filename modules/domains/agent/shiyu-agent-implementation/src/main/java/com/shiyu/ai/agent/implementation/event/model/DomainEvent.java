package com.shiyu.ai.agent.implementation.event.model;

import java.time.Instant;
import java.util.UUID;

/**
 * 所有领域事件的基类。构造时生成去连字符的 UUID 事件标识并记录发生时刻，事件类型由子类固定传入；
 * 事件经 {@code EventPublisher} 以 Spring 应用事件发布，监听器异步消费。
 */
public abstract class DomainEvent {

    /** 事件唯一标识，构造时生成的去连字符 UUID。 */
    private final String eventId;
    /** 事件发生时刻，构造时取当前时间。 */
    private final Instant occurredAt;
    /** 事件类型字符串，由子类固定传入，如 {@code AGENT_EXECUTION_STARTED}。 */
    private final String eventType;

    /**
     * 初始化事件标识与发生时刻。
     *
     * @param eventType 事件类型字符串，由子类固定传入
     */
    protected DomainEvent(String eventType) {
        this.eventId = UUID.randomUUID().toString().replace("-", "");
        this.occurredAt = Instant.now();
        this.eventType = eventType;
    }

    /** 返回事件唯一标识。 */
    public String getEventId() {
        return eventId;
    }

    /** 返回事件发生时刻。 */
    public Instant getOccurredAt() {
        return occurredAt;
    }

    /** 返回事件类型字符串。 */
    public String getEventType() {
        return eventType;
    }
}
