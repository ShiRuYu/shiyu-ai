package com.shiyu.ai.agent.implementation.event.listener;

import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * 消费 Kafka 中的 Agent 执行 / 审计事件信封（引入 event-kafka 时的消费端）。
 *
 * <p>outbox relay 把全部领域事件投递到同一主题（消息键是租户 id，同一租户的事件
 * 落在同一分区，顺序得以保持），这里以独立消费组按主题消费、解析信封后同步分发给
 * {@code AgentEventListener} / {@code AuditEventListener} 的处理逻辑，与进程内直发、
 * JDBC outbox 两条路径等价；切换到 Kafka 后执行日志与审计落库不再静默丢失。
 * 用量等其他类型事件跳过（用量由 governance 的消费组处理，各消费组位点独立、
 * 互不影响）。
 *
 * <p>失败处理：解析或落库抛错时由容器错误处理重试 3 次，仍失败进死信主题
 * {@code shiyu.domain-events.v1.dlq}，不静默丢弃。幂等：Kafka 至少一次投递，
 * 审计落库以信封 eventId 为幂等键（唯一索引），落库成功后位点提交失败时重投冲突跳过；
 * 执行事件只记日志，重投只多一条日志。消费组首次启动从最早位点消费，
 * Kafka 模式期间积压未被审计落库的存量事件会被补处理一次。
 */
@Slf4j
@Component
@ConditionalOnClass(
        name = "com.shiyu.ai.common.event.config.KafkaEventAutoConfiguration")
public class AgentAuditKafkaConsumer {

    /** 信封同步分发器，解析出的信封经它交给 Agent/Audit 处理逻辑。 */
    private final AgentAuditEventDispatcher dispatcher;

    /**
     * 创建 Kafka Agent/Audit 消费者。
     *
     * @param dispatcher Agent/Audit 信封同步分发器
     */
    public AgentAuditKafkaConsumer(AgentAuditEventDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    /**
     * 消费一条 Kafka 领域事件：明确为其他类型的事件跳过，Agent/Audit 事件解析
     * 信封后同步分发；残缺消息或落库失败带坐标记录 warn 后抛出，进容器重试/死信。
     *
     * @param record Kafka 消息，消息体为 outbox 写出的信封 JSON
     */
    @KafkaListener(
            topics = "${shiyu.infrastructure.event.topic:shiyu.domain-events.v1}",
            groupId = "${shiyu.infrastructure.event.agent-consumer-group:shiyu-agent-events}",
            containerFactory = "agentListenerContainerFactory")
    public void onAgentAuditEvent(ConsumerRecord<String, String> record) {
        DomainEventEnvelope<?> envelope = null;
        try {
            envelope = AgentAuditEventPayload.parse(record.value(), null);
            if (envelope == null) {
                log.debug(
                        "Skipping non-agent/audit domain event: topic={}, partition={},"
                                + " offset={}",
                        record.topic(),
                        record.partition(),
                        record.offset());
                return;
            }
            dispatcher.dispatch(envelope);
        } catch (RuntimeException failure) {
            log.warn(
                    "Agent/audit event consumption failed, will retry/dead-letter: topic={},"
                            + " partition={}, offset={}, key={}, eventId={}, eventType={},"
                            + " tenantId={}, correlationId={}",
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    record.key(),
                    envelope == null ? null : envelope.eventId(),
                    envelope == null ? null : envelope.eventType(),
                    envelope == null ? null : envelope.tenantId(),
                    envelope == null ? null : envelope.correlationId(),
                    failure);
            throw failure;
        }
    }
}
