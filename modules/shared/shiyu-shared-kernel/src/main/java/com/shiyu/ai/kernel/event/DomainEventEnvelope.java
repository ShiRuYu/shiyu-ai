package com.shiyu.ai.kernel.event;

import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 封装 Domain 事件 Envelope 相关的不可变数据及其字段约束。
 *
 * <p>{@code eventId} 是事件在端到端的唯一标识：outbox 行的主键、Kafka 消息键都用它，
 * 不再由投递侧现造 UUID。构造时不传或传空时自动生成一个随机 UUID，旧的五参数构造
 * 保持可用，行为不变。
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
     * @param tenantId 租户标识。
     * @param userId 用户标识。
     * @param correlationId 关联标识。
     * @param occurredAt 发生时间。
     * @param event 事件本身。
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
