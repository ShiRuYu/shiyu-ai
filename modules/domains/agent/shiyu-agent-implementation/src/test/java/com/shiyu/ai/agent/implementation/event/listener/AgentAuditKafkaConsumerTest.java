package com.shiyu.ai.agent.implementation.event.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.Map;

/**
 * 验证 Agent/Audit Kafka 消费者：审计事件落库、执行事件被处理、用量等其他
 * 类型跳过、存量无 eventType 审计载荷按形状补处理、残缺消息与落库失败抛错
 * 进容器重试/死信。
 */
class AgentAuditKafkaConsumerTest {

    private final AuditLogRepository auditLogRepository = mock(AuditLogRepository.class);
    private final AgentAuditKafkaConsumer consumer =
            new AgentAuditKafkaConsumer(
                    new AgentAuditEventDispatcher(
                            new AgentEventListener(),
                            new AuditEventListener(auditLogRepository)));

    @Test
    void insertsAuditLogFromKafkaPayload() {
        consumer.onAgentAuditEvent(
                record(
                        payloadWithEventType(
                                envelope(
                                        new AuditEvent(
                                                "create",
                                                "agent",
                                                "a1",
                                                "{}",
                                                "127.0.0.1",
                                                "SUCCESS",
                                                null,
                                                3L)))));

        ArgumentCaptor<AuditLogBO> recordCaptor = ArgumentCaptor.captor();
        verify(auditLogRepository).insert(eq(new TenantId(7L)), recordCaptor.capture());
        assertEquals("create", recordCaptor.getValue().getAction());
        assertEquals(11L, recordCaptor.getValue().getUserId());
    }

    @Test
    void insertsAuditLogFromLegacyPayloadWithoutEventType() {
        ObjectNode root =
                (ObjectNode)
                        JSONUtils.getObjectMapper()
                                .readTree(
                                        JSONUtils.toJsonString(
                                                envelope(
                                                        new AuditEvent(
                                                                "delete",
                                                                "agent",
                                                                "a2",
                                                                null,
                                                                null,
                                                                "SUCCESS",
                                                                null,
                                                                0L))));
        root.remove("eventType");

        consumer.onAgentAuditEvent(
                record(JSONUtils.getObjectMapper().writeValueAsString(root)));

        ArgumentCaptor<AuditLogBO> recordCaptor = ArgumentCaptor.captor();
        verify(auditLogRepository).insert(eq(new TenantId(7L)), recordCaptor.capture());
        assertEquals("delete", recordCaptor.getValue().getAction());
    }

    @Test
    void handlesExecutionEventFromKafkaPayload() {
        consumer.onAgentAuditEvent(
                record(
                        payloadWithEventType(
                                envelope(
                                        new AgentExecutionCompletedEvent(
                                                "run-1", "agent-1", Map.of("ok", true), 12L)))));

        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void skipsUsageEventFromKafkaPayload() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"sourceType":"MODEL_INVOCATION","sourceId":"s-1"},
                 "eventType":"governance.usage.measured"}""";

        consumer.onAgentAuditEvent(record(payload));

        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void malformedDeclaredAuditPayloadThrowsForRetryAndDeadLetter() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"targetType":"agent"},"eventType":"AUDIT"}""";

        assertThrows(
                IllegalStateException.class, () -> consumer.onAgentAuditEvent(record(payload)));
        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void auditInsertFailurePropagatesForRetryAndDeadLetter() {
        doThrow(new IllegalStateException("db down"))
                .when(auditLogRepository)
                .insert(any(), any());

        assertThrows(
                IllegalStateException.class,
                () ->
                        consumer.onAgentAuditEvent(
                                record(
                                        payloadWithEventType(
                                                envelope(
                                                        new AuditEvent(
                                                                "create",
                                                                "agent",
                                                                "a1",
                                                                null,
                                                                null,
                                                                "SUCCESS",
                                                                null,
                                                                0L))))));
    }

    private static <E extends DomainEvent> DomainEventEnvelope<E> envelope(E event) {
        return new DomainEventEnvelope<>(
                "event-1",
                new TenantId(7L),
                new UserId(11L),
                new CorrelationId("corr-1"),
                Instant.parse("2026-11-27T00:00:00Z"),
                event);
    }

    /** 模拟 outbox relay 投递到 Kafka 的消息体：信封 JSON 顶层注入 eventType。 */
    private static String payloadWithEventType(DomainEventEnvelope<?> envelope) {
        ObjectNode root =
                (ObjectNode)
                        JSONUtils.getObjectMapper().readTree(JSONUtils.toJsonString(envelope));
        root.put("eventType", envelope.eventType());
        return JSONUtils.getObjectMapper().writeValueAsString(root);
    }

    private static ConsumerRecord<String, String> record(String payload) {
        return new ConsumerRecord<>("shiyu.domain-events.v1", 0, 0L, "7", payload);
    }
}
