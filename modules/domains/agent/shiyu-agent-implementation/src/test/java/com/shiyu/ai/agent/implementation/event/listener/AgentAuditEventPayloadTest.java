package com.shiyu.ai.agent.implementation.event.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionFailedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.Map;

/**
 * 验证 Agent/Audit 信封 JSON 的往返解析：outbox 落行注入 eventType 的载荷与
 * 存量无 eventType 载荷（按形状推断）都能解析回原事件，其他域事件跳过，
 * 声明为 Agent/Audit 但残缺的载荷抛错进重试/死信。这是 outbox/Kafka 两路
 * 不丢执行日志与审计落库的前提。
 */
class AgentAuditEventPayloadTest {

    @Test
    void roundTripsAuditEnvelopeWithInjectedEventType() {
        DomainEventEnvelope<AuditEvent> envelope =
                envelope(
                        new AuditEvent(
                                "create", "agent", "a1", "{}", "127.0.0.1", "SUCCESS", null, 3L));

        DomainEventEnvelope<?> parsed =
                AgentAuditEventPayload.parse(payloadWithEventType(envelope), null);

        assertEquals(envelope.eventId(), parsed.eventId());
        assertEquals(envelope.tenantId(), parsed.tenantId());
        assertEquals(envelope.userId(), parsed.userId());
        assertEquals(envelope.correlationId(), parsed.correlationId());
        assertEquals(envelope.occurredAt(), parsed.occurredAt());
        AuditEvent event = (AuditEvent) parsed.event();
        assertEquals("create", event.getAction());
        assertEquals("agent", event.getTargetType());
        assertEquals("a1", event.getTargetId());
        assertEquals("{}", event.getDetail());
        assertEquals("127.0.0.1", event.getIp());
        assertEquals("SUCCESS", event.getResult());
        assertNull(event.getErrorMsg());
        assertEquals(3L, event.getDurationMs());
    }

    @Test
    void roundTripsExecutionEnvelopes() {
        DomainEventEnvelope<?> started =
                AgentAuditEventPayload.parse(
                        payloadWithEventType(
                                envelope(
                                        new AgentExecutionStartedEvent(
                                                "run-1", "agent-1", Map.of("q", "x")))),
                        null);
        assertTrue(started.event() instanceof AgentExecutionStartedEvent);
        assertEquals("run-1", ((AgentExecutionStartedEvent) started.event()).getExecutionId());
        assertEquals("x", ((AgentExecutionStartedEvent) started.event()).getInput().get("q"));

        DomainEventEnvelope<?> completed =
                AgentAuditEventPayload.parse(
                        payloadWithEventType(
                                envelope(
                                        new AgentExecutionCompletedEvent(
                                                "run-1", "agent-1", Map.of("ok", true), 12L))),
                        null);
        assertTrue(completed.event() instanceof AgentExecutionCompletedEvent);
        assertEquals(12L, ((AgentExecutionCompletedEvent) completed.event()).getDurationMs());

        DomainEventEnvelope<?> failed =
                AgentAuditEventPayload.parse(
                        payloadWithEventType(
                                envelope(
                                        new AgentExecutionFailedEvent(
                                                "run-1", "agent-1", "AGENT_EXECUTION_FAILED"))),
                        null);
        assertTrue(failed.event() instanceof AgentExecutionFailedEvent);
        assertEquals(
                "AGENT_EXECUTION_FAILED",
                ((AgentExecutionFailedEvent) failed.event()).getErrorMessage());
    }

    @Test
    void parsesLegacyPayloadWithoutEventTypeByShape() {
        String auditPayload =
                payloadWithoutEventType(
                        envelope(
                                new AuditEvent(
                                        "delete", "agent", "a2", null, null, "SUCCESS", null, 0L)));
        DomainEventEnvelope<?> audit = AgentAuditEventPayload.parse(auditPayload, null);
        assertTrue(audit.event() instanceof AuditEvent);
        assertEquals("delete", ((AuditEvent) audit.event()).getAction());

        String startedPayload =
                payloadWithoutEventType(
                        envelope(new AgentExecutionStartedEvent("run-2", "agent-2", Map.of())));
        DomainEventEnvelope<?> started = AgentAuditEventPayload.parse(startedPayload, null);
        assertTrue(started.event() instanceof AgentExecutionStartedEvent);
    }

    @Test
    void usesOutboxEventTypeHintWhenPayloadHasNone() {
        String payload =
                payloadWithoutEventType(
                        envelope(
                                new AuditEvent(
                                        "update", "agent", "a3", null, null, "FAILED",
                                        "boom", 1L)));

        DomainEventEnvelope<?> parsed = AgentAuditEventPayload.parse(payload, "AUDIT");

        assertTrue(parsed.event() instanceof AuditEvent);
        assertEquals("boom", ((AuditEvent) parsed.event()).getErrorMsg());
    }

    @Test
    void skipsOtherDomainEvents() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"sourceType":"MODEL_INVOCATION","sourceId":"s-1"},
                 "eventType":"governance.usage.measured"}""";

        assertNull(AgentAuditEventPayload.parse(payload, null));
    }

    @Test
    void malformedDeclaredAuditPayloadThrowsInsteadOfBeingSkipped() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"targetType":"agent"},"eventType":"AUDIT"}""";

        assertThrows(
                IllegalStateException.class, () -> AgentAuditEventPayload.parse(payload, null));
    }

    @Test
    void blankPayloadThrowsInsteadOfBeingSkipped() {
        assertThrows(
                IllegalStateException.class, () -> AgentAuditEventPayload.parse(null, null));
        assertThrows(
                IllegalStateException.class, () -> AgentAuditEventPayload.parse("  ", null));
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

    /** 模拟 outbox 落行写出的 payload：信封 JSON 顶层注入 eventType。 */
    private static String payloadWithEventType(DomainEventEnvelope<?> envelope) {
        ObjectNode root =
                (ObjectNode)
                        JSONUtils.getObjectMapper().readTree(JSONUtils.toJsonString(envelope));
        root.put("eventType", envelope.eventType());
        return JSONUtils.getObjectMapper().writeValueAsString(root);
    }

    /** 模拟存量 payload：去掉顶层 eventType（若序列化本身带了也一并去掉）。 */
    private static String payloadWithoutEventType(DomainEventEnvelope<?> envelope) {
        ObjectNode root =
                (ObjectNode)
                        JSONUtils.getObjectMapper().readTree(JSONUtils.toJsonString(envelope));
        root.remove("eventType");
        return JSONUtils.getObjectMapper().writeValueAsString(root);
    }
}
