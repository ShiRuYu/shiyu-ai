package com.shiyu.ai.governance.implementation.usage.event;

import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 接收进程内直发模式下以 Spring 事件投递的用量信封并落库。
 *
 * <p>{@code UsageEventListener} 经
 * {@code DomainEventPublisher} 投递的信封以 Spring 事件到达这里，再调同一个
 * {@code UsageGovernance.record()} 落库。引入 event-kafka 时不走这里（由
 * {@code UsageMeasurementKafkaConsumer} 从 Kafka 消费），outbox 行与 Kafka
 * 消息都不会再以 Spring 事件投递，不会重复记账。
 *
 * <p>参数用通配信封再按事件本体过滤：信封泛型在运行时擦除，声明
 * {@code DomainEventEnvelope<UsageMeasurement>} 无法靠 Spring 的泛型匹配精确分发，
 * 总线上其他领域事件信封（如审计、Agent 执行）到达时直接忽略，不串扰、不抛错。
 */
@Slf4j
@Component
public class UsageMeasurementEventListener {

    /** 用量记账契约，信封最终经它落库。 */
    private final UsageGovernance usageGovernance;

    /**
     * 创建监听器。
     *
     * @param usageGovernance 用量记账契约（落库入口）。
     */
    public UsageMeasurementEventListener(UsageGovernance usageGovernance) {
        this.usageGovernance = usageGovernance;
    }

    /**
     * 接收用量事件信封并落库：租户隔离与幂等语义与直调 {@code record()} 时一致，
     * actor 从信封的租户/用户重建，调用前建立租户上下文。失败时带信封关键字段
     * 记录堆栈后原样抛出，保持发布方感知失败的语义。
     *
     * @param envelope 领域事件信封；事件本体为用量计量时才处理，其余忽略。
     */
    @EventListener
    public void onUsageMeasured(DomainEventEnvelope<?> envelope) {
        if (envelope == null || !(envelope.event() instanceof UsageMeasurement)) {
            return;
        }
        @SuppressWarnings("unchecked")
        DomainEventEnvelope<UsageMeasurement> usageEnvelope =
                (DomainEventEnvelope<UsageMeasurement>) envelope;
        try {
            ActorContext actor =
                    new ActorContext(usageEnvelope.tenantId(), usageEnvelope.userId(), false);
            TenantScope.withTenant(
                    usageEnvelope.tenantId(),
                    () -> {
                        usageGovernance.record(actor, usageEnvelope);
                        return null;
                    });
        } catch (RuntimeException failure) {
            UsageMeasurement event = usageEnvelope.event();
            log.error(
                    "Usage event recording failed: eventId={}, eventType={}, tenantId={},"
                            + " userId={}, correlationId={}, sourceType={}, sourceId={},"
                            + " generationRunId={}, sessionId={}",
                    usageEnvelope.eventId(),
                    usageEnvelope.eventType(),
                    usageEnvelope.tenantId(),
                    usageEnvelope.userId(),
                    usageEnvelope.correlationId(),
                    event == null ? null : event.sourceType(),
                    event == null ? null : event.sourceId(),
                    event == null ? null : event.attributes().get("generationRunId"),
                    event == null ? null : event.attributes().get("sessionId"),
                    failure);
            throw failure;
        }
    }
}
