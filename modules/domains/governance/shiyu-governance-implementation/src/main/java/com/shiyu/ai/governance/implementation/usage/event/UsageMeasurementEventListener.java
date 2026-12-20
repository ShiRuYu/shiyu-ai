package com.shiyu.ai.governance.implementation.usage.event;

import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 接收 in-process 模式下以 Spring 事件投递的用量信封并落库。
 *
 * <p>{@code UsageEventListener} 经
 * {@code DomainEventPublisher} 投递的信封以 Spring 事件到达这里，再调同一个
 * {@code UsageGovernance.record()} 落库。kafka provider 下不走这里（由
 * {@code UsageMeasurementKafkaConsumer} 从 Kafka 消费），outbox 行与 Kafka
 * 消息都不会再以 Spring 事件投递，不会重复记账。
 */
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
     * actor 从信封的租户/用户重建，调用前建立租户上下文。
     *
     * @param envelope 用量事件信封。
     */
    @EventListener
    public void onUsageMeasured(DomainEventEnvelope<UsageMeasurement> envelope) {
        ActorContext actor = new ActorContext(envelope.tenantId(), envelope.userId(), false);
        TenantScope.withTenant(
                envelope.tenantId(),
                () -> {
                    usageGovernance.record(actor, envelope);
                    return null;
                });
    }
}
