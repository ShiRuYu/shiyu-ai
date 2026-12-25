package com.shiyu.ai.agent.implementation.event.listener;

import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionFailedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

/**
 * 解析 outbox / Kafka 投递的 Agent 执行与审计事件信封 JSON。
 *
 * <p>投递侧写出的是信封 JSON 并带 {@code eventType}（outbox 落行时注入，见
 * {@code JdbcOutboxEventPublisher}）；同一主题 / outbox 表上还有用量等其他领域事件，
 * 解析前先按类型分流：明确为其他类型的事件返回 {@code null} 由调用方跳过；声明为
 * Agent/Audit 事件但形状残缺的消息抛错，交给 relay / 消费容器重试与死信，而不是
 * 当作其他事件静默丢弃。
 *
 * <p>兼容存量载荷：早期 payload 不带 {@code eventType}，outbox 路可由行上的
 * event_type 列补齐（{@code eventTypeHint}），Kafka 路只能按事件本体形状推断
 * （审计看 action+targetType，执行事件看 executionId+agentId 及 input/output/
 * errorMessage 字段）；形状无法识别时返回 {@code null} 跳过，与用量消费端对
 * 明确非用量事件的跳过语义一致。
 */
final class AgentAuditEventPayload {

    /** 执行开始事件类型，与 {@code AgentExecutionStartedEvent.eventType()} 一致。 */
    static final String EXECUTION_STARTED_EVENT_TYPE = "AGENT_EXECUTION_STARTED";

    /** 执行完成事件类型，与 {@code AgentExecutionCompletedEvent.eventType()} 一致。 */
    static final String EXECUTION_COMPLETED_EVENT_TYPE = "AGENT_EXECUTION_COMPLETED";

    /** 执行失败事件类型，与 {@code AgentExecutionFailedEvent.eventType()} 一致。 */
    static final String EXECUTION_FAILED_EVENT_TYPE = "AGENT_EXECUTION_FAILED";

    /** 审计事件类型，与 {@code AuditEvent.eventType()} 一致。 */
    static final String AUDIT_EVENT_TYPE = "AUDIT";

    /** 用量事件类型，与 governance 的 {@code UsageMeasurement.eventType()} 一致。 */
    static final String USAGE_MEASURED_EVENT_TYPE = "governance.usage.measured";

    private AgentAuditEventPayload() {}

    /**
     * 判断类型是否为本域消费的 Agent 执行 / 审计事件。
     *
     * @param eventType 事件类型，可为 null
     * @return true 表示由 Agent/Audit 监听处理
     */
    static boolean isAgentAuditType(String eventType) {
        return EXECUTION_STARTED_EVENT_TYPE.equals(eventType)
                || EXECUTION_COMPLETED_EVENT_TYPE.equals(eventType)
                || EXECUTION_FAILED_EVENT_TYPE.equals(eventType)
                || AUDIT_EVENT_TYPE.equals(eventType);
    }

    /**
     * 解析信封 JSON 为 Agent 执行 / 审计事件信封；其他类型事件返回 {@code null}。
     *
     * @param payload 信封 JSON（outbox 行 payload 或 Kafka 消息体）
     * @param eventTypeHint 载荷外已知的事件类型（outbox 行的 event_type 列），
     *     Kafka 路无此信息传 null；载荷自带 eventType 时以载荷为准
     * @return Agent 执行 / 审计事件信封；明确为其他类型或形状无法识别的存量载荷
     *     返回 {@code null}
     * @throws IllegalStateException 载荷为空、不是 JSON 对象，或声明为
     *     Agent/Audit 事件但缺关键字段时
     */
    static DomainEventEnvelope<?> parse(String payload, String eventTypeHint) {
        if (payload == null || payload.isBlank()) {
            throw new IllegalStateException("Malformed agent/audit event payload: blank");
        }
        JsonNode root = JSONUtils.parseObject(payload, JsonNode.class);
        if (root == null || !root.isObject()) {
            throw new IllegalStateException(
                    "Malformed agent/audit event payload: not a JSON object");
        }
        String eventType = root.path("eventType").asText(null);
        if (eventType == null) {
            eventType = eventTypeHint;
        }
        if (eventType == null) {
            eventType = inferEventType(root.path("event"));
        }
        if (eventType == null || !isAgentAuditType(eventType)) {
            return null;
        }
        if (!root.path("event").isObject()) {
            throw malformed(root, eventType, "event object missing");
        }
        DomainEventEnvelope<?> envelope =
                switch (eventType) {
                    case EXECUTION_STARTED_EVENT_TYPE ->
                            JSONUtils.parseObject(
                                    payload,
                                    new TypeReference<
                                            DomainEventEnvelope<
                                                    AgentExecutionStartedEvent>>() {});
                    case EXECUTION_COMPLETED_EVENT_TYPE ->
                            JSONUtils.parseObject(
                                    payload,
                                    new TypeReference<
                                            DomainEventEnvelope<
                                                    AgentExecutionCompletedEvent>>() {});
                    case EXECUTION_FAILED_EVENT_TYPE ->
                            JSONUtils.parseObject(
                                    payload,
                                    new TypeReference<
                                            DomainEventEnvelope<
                                                    AgentExecutionFailedEvent>>() {});
                    case AUDIT_EVENT_TYPE ->
                            JSONUtils.parseObject(
                                    payload,
                                    new TypeReference<DomainEventEnvelope<AuditEvent>>() {});
                    default -> throw malformed(root, eventType, "unsupported event type");
                };
        validate(root, eventType, envelope);
        return envelope;
    }

    /**
     * 存量无 eventType 载荷的形状推断：字段组合与各事件的序列化形状一一对应，
     * 无法识别返回 null（调用方跳过，不误吞其他域事件）。
     */
    private static String inferEventType(JsonNode event) {
        if (!event.isObject()) {
            return null;
        }
        if (event.has("action") && event.has("targetType")) {
            return AUDIT_EVENT_TYPE;
        }
        if (event.has("executionId") && event.has("agentId")) {
            if (event.has("input")) {
                return EXECUTION_STARTED_EVENT_TYPE;
            }
            if (event.has("output")) {
                return EXECUTION_COMPLETED_EVENT_TYPE;
            }
            if (event.has("errorMessage")) {
                return EXECUTION_FAILED_EVENT_TYPE;
            }
        }
        return null;
    }

    /** 声明为 Agent/Audit 事件时关键字段必须齐全，缺失按残缺消息抛错进重试/死信。 */
    private static void validate(
            JsonNode root, String eventType, DomainEventEnvelope<?> envelope) {
        boolean valid =
                switch (envelope.event()) {
                    case AgentExecutionStartedEvent event ->
                            isPresent(event.getExecutionId()) && isPresent(event.getAgentId());
                    case AgentExecutionCompletedEvent event ->
                            isPresent(event.getExecutionId()) && isPresent(event.getAgentId());
                    case AgentExecutionFailedEvent event ->
                            isPresent(event.getExecutionId()) && isPresent(event.getAgentId());
                    case AuditEvent event -> isPresent(event.getAction());
                    default -> false;
                };
        if (!valid) {
            throw malformed(root, eventType, "required event fields missing");
        }
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    private static IllegalStateException malformed(
            JsonNode root, String eventType, String reason) {
        return new IllegalStateException(
                "Malformed agent/audit event payload: eventId="
                        + root.path("eventId").asText(null)
                        + ", eventType="
                        + eventType
                        + ", reason="
                        + reason);
    }
}
