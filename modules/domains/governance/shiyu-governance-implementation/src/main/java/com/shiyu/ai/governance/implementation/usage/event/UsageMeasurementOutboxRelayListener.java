package com.shiyu.ai.governance.implementation.usage.event;

import com.shiyu.ai.common.event.outbox.OutboxRelayedEvent;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 接收并处理 postgres-outbox relay 投递的用量事件。
 *
 * <p>postgres-outbox provider 下的消费端：outbox relay 把行以 {@link OutboxRelayedEvent}
 * 发到进程内 Spring 事件总线，这里解析信封后调同一个 {@code UsageGovernance.record()}
 * 落库，与 in-process（{@code UsageMeasurementEventListener}）、kafka
 * （{@code UsageMeasurementKafkaConsumer}）两条路径等价。
 *
 * <p>监听器必须是同步的：relay 以"同步派发无人抛错"判定投递成功并标记已发布，
 * 解析或落库失败必须抛回 relay 触发退避重试、耗尽进死信，而不是吞掉后被标记
 * 已发布造成静默丢失。非用量事件同样抛错——本 provider 下没有其他消费者，
 * 未知类型静默跳过等于丢弃，抛错进死信后 payload 保留可人工恢复。
 *
 * <p>幂等与 kafka 路一致：不依赖消费端 inbox，{@code record()} 底层的唯一约束
 * （租户、sourceType、sourceId）保证至少一次投递下重复到达只记一次。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "shiyu.infrastructure.event",
        name = "provider",
        havingValue = "postgres-outbox")
public class UsageMeasurementOutboxRelayListener {

    /** 用量治理服务，relay 事件解析出的用量信封经其 record() 幂等落库。 */
    private final UsageGovernance usageGovernance;

    /**
     * 注入用量落库入口；本监听器只在 postgres-outbox provider 下装配。
     *
     * @param usageGovernance 用量治理服务，relay 事件解析出的用量信封经其 record() 落库
     */
    public UsageMeasurementOutboxRelayListener(UsageGovernance usageGovernance) {
        this.usageGovernance = usageGovernance;
    }

    /**
     * 接收 relay 投递的 outbox 事件并落库：actor 从信封的租户/用户重建，
     * 调用前建立租户上下文。无法识别为用量事件时抛错，交 relay 重试/死信。
     *
     * @param relayed relay 投递的 outbox 行事件，payload 为信封 JSON。
     */
    @EventListener
    public void onOutboxRelayed(OutboxRelayedEvent relayed) {
        DomainEventEnvelope<UsageMeasurement> envelope = null;
        try {
            envelope = UsageEventPayload.parse(relayed.payload());
            if (envelope == null) {
                throw new IllegalStateException(
                        "No consumer for outbox event: eventId="
                                + relayed.eventId()
                                + ", eventType="
                                + relayed.eventType());
            }
            ActorContext actor =
                    new ActorContext(envelope.tenantId(), envelope.userId(), false);
            DomainEventEnvelope<UsageMeasurement> usageEnvelope = envelope;
            TenantScope.withTenant(
                    envelope.tenantId(),
                    () -> {
                        usageGovernance.record(actor, usageEnvelope);
                        return null;
                    });
        } catch (RuntimeException failure) {
            UsageMeasurement event = envelope == null ? null : envelope.event();
            log.error(
                    "Outbox usage event recording failed: eventId={}, eventType={},"
                            + " tenantId={}, userId={}, correlationId={}, sourceType={},"
                            + " sourceId={}",
                    relayed.eventId(),
                    relayed.eventType(),
                    envelope == null ? null : envelope.tenantId(),
                    envelope == null ? null : envelope.userId(),
                    envelope == null ? null : envelope.correlationId(),
                    event == null ? null : event.sourceType(),
                    event == null ? null : event.sourceId(),
                    failure);
            throw failure;
        }
    }
}
