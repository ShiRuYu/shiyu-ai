package com.shiyu.ai.common.event.outbox;

import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;

/**
 * postgres-outbox relay 把 outbox 行投递到进程内 Spring 事件总线时发布的事件。
 *
 * <p>订阅者收到的是行里的原始内容：{@code payload} 是 publish 时写入的信封全文 JSON
 * （{@link com.shiyu.ai.kernel.event.DomainEventEnvelope} 的序列化结果），由订阅方按
 * eventType 自行解析。outbox 只保证至少一次投递：任一订阅者同步处理抛错都会触发 relay
 * 重试，因此消费必须是幂等的；异步（{@code @Async}）订阅者的失败 relay 看不到，需订阅方
 * 自己处理。
 */
public record OutboxRelayedEvent(
        String eventId,
        String eventType,
        TenantId tenantId,
        UserId userId,
        CorrelationId correlationId,
        Instant occurredAt,
        String payload) {}
