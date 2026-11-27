package com.shiyu.ai.governance.implementation.usage.event;

import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 接收并处理 用量 事件 相关事件或请求，并推进后续业务流程。
 *
 * <p>in-process provider 下的消费端：{@code UsageEventListener} 经
 * {@code DomainEventPublisher} 投递的信封以 Spring 事件到达这里，再调同一个
 * {@code UsageGovernance.record()} 落库。kafka provider 下不走这里（由
 * {@code UsageMeasurementKafkaConsumer} 从 Kafka 消费），outbox 行与 Kafka
 * 消息都不会再以 Spring 事件投递，不会重复记账。
 */
@Component
public class UsageMeasurementEventListener {

    /**
     * usageGovernance 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final UsageGovernance usageGovernance;

    /**
     * 执行 用量 事件 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param usageGovernance 用于完成本次业务处理的 usageGovernance 参数。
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
