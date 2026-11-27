package com.shiyu.ai.governance.implementation.usage.event;

import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 接收并处理 Kafka 用量事件 相关事件或请求，并推进后续业务流程。
 *
 * <p>kafka provider 下的消费端：outbox relay 把用量事件投递到
 * {@code shiyu.domain-events.v1} 主题（消息键是租户 id，同一租户的事件落在同一
 * 分区，顺序得以保持），这里按主题消费、解析信封后调同一个
 * {@code UsageGovernance.record()} 落库。
 *
 * <p>幂等：不依赖消费端 inbox。{@code record()} 底层的唯一约束（租户、sourceType、
 * sourceId）保证同一用量事件重复投递只记一次，且重复时不重复推送实时用量；
 * inbox 先写后落库的顺序会在落库失败重试时丢事件（写了 inbox、record 失败，
 * 重投时 inbox 已存在会被跳过），所以这里不走 inbox。
 *
 * <p>失败处理：解析或落库抛错时由容器错误处理重试 3 次，仍失败进死信主题
 * {@code shiyu.domain-events.v1.dlq}，不静默丢弃。
 */
@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "shiyu.infrastructure.event",
        name = "provider",
        havingValue = "kafka")
public class UsageMeasurementKafkaConsumer {

    /**
     * usageGovernance 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final UsageGovernance usageGovernance;

    /**
     * 执行 Kafka 用量事件 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param usageGovernance 用于完成本次业务处理的 usageGovernance 参数。
     */
    public UsageMeasurementKafkaConsumer(UsageGovernance usageGovernance) {
        this.usageGovernance = usageGovernance;
    }

    /**
     * 消费一条 Kafka 用量事件：非用量事件跳过，用量事件解析信封后落库。
     *
     * @param record Kafka 消息，消息体为 outbox 写出的信封 JSON。
     */
    @KafkaListener(
            topics = "${shiyu.infrastructure.event.topic:shiyu.domain-events.v1}",
            groupId = "${shiyu.infrastructure.event.usage-consumer-group:shiyu-governance-usage}",
            containerFactory = "usageListenerContainerFactory")
    public void onUsageEvent(ConsumerRecord<String, String> record) {
        DomainEventEnvelope<UsageMeasurement> envelope =
                UsageEventPayload.parse(record.value());
        if (envelope == null) {
            log.debug(
                    "Skipping non-usage domain event: topic={}, partition={}, offset={}",
                    record.topic(),
                    record.partition(),
                    record.offset());
            return;
        }
        ActorContext actor = new ActorContext(envelope.tenantId(), envelope.userId(), false);
        TenantScope.withTenant(
                envelope.tenantId(),
                () -> {
                    usageGovernance.record(actor, envelope);
                    return null;
                });
    }
}
