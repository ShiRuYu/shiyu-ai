package com.shiyu.ai.kernel.event;

import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 领域事件信封：事件本体加端到端追踪元信息，发布、落 outbox、消费都以它为单位。
 * tenantId、userId、correlationId、occurredAt、event 必填。
 *
 * @param eventId 事件唯一标识，outbox 主键与 Kafka 消息键都用它；
 *     不传或传空时自动生成随机 UUID
 * @param tenantId 事件所属租户
 * @param userId 触发事件的用户
 * @param correlationId 关联标识，串联同一次业务操作的多个事件
 * @param occurredAt 事件发生时间
 * @param event 事件本体
 */
public record DomainEventEnvelope<E extends DomainEvent>(
        String eventId,
        TenantId tenantId,
        UserId userId,
        CorrelationId correlationId,
        Instant occurredAt,
        E event) {

    public DomainEventEnvelope {
        eventId =
                eventId == null || eventId.isBlank()
                        ? UUID.randomUUID().toString()
                        : eventId;
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
        Objects.requireNonNull(correlationId, "correlationId must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(event, "event must not be null");
    }

    /**
     * 沿用旧的五参数构造，{@code eventId} 自动生成。
     *
     * @param tenantId 事件所属租户，消费与 outbox 落库按此隔离。
     * @param userId 触发事件的用户。
     * @param correlationId 关联标识，串联同一次业务操作的多个事件。
     * @param occurredAt 事件发生时间。
     * @param event 事件本体。
     */
    public DomainEventEnvelope(
            TenantId tenantId,
            UserId userId,
            CorrelationId correlationId,
            Instant occurredAt,
            E event) {
        this(null, tenantId, userId, correlationId, occurredAt, event);
    }

    public String eventType() {
        return event.eventType();
    }
}
