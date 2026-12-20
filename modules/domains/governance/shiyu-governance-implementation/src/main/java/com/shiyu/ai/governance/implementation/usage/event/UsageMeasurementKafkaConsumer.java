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
 * 消费 Kafka 中的用量事件信封并落库（kafka 模式的消费端）。
 *
 * <p>outbox relay 把用量事件投递到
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

    /** 用量记账契约，信封最终经它落库。 */
    private final UsageGovernance usageGovernance;

    /**
     * 创建 Kafka 用量消费者。
     *
     * @param usageGovernance 用量记账契约（落库入口）。
     */
    public UsageMeasurementKafkaConsumer(UsageGovernance usageGovernance) {
        this.usageGovernance = usageGovernance;
    }

    /**
     * 消费一条 Kafka 用量事件：明确为其他类型的非用量事件跳过，用量事件解析
     * 信封后落库；残缺消息或落库失败带坐标记录 warn 后抛出，进容器重试/死信。
     *
     * @param record Kafka 消息，消息体为 outbox 写出的信封 JSON。
     */
    @KafkaListener(
            topics = "${shiyu.infrastructure.event.topic:shiyu.domain-events.v1}",
            groupId = "${shiyu.infrastructure.event.usage-consumer-group:shiyu-governance-usage}",
            containerFactory = "usageListenerContainerFactory")
    public void onUsageEvent(ConsumerRecord<String, String> record) {
        DomainEventEnvelope<UsageMeasurement> envelope = null;
        try {
            envelope = UsageEventPayload.parse(record.value());
            if (envelope == null) {
                log.debug(
                        "Skipping non-usage domain event: topic={}, partition={}, offset={}",
                        record.topic(),
                        record.partition(),
                        record.offset());
                return;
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
            log.warn(
                    "Usage event consumption failed, will retry/dead-letter: topic={},"
                            + " partition={}, offset={}, key={}, eventId={}, tenantId={},"
                            + " correlationId={}, sourceType={}, sourceId={}",
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    record.key(),
                    envelope == null ? null : envelope.eventId(),
                    envelope == null ? null : envelope.tenantId(),
                    envelope == null ? null : envelope.correlationId(),
                    event == null ? null : event.sourceType(),
                    event == null ? null : event.sourceId(),
                    failure);
            throw failure;
        }
    }
}
