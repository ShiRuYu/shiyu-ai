package com.shiyu.ai.governance.implementation.usage.event;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

/**
 * 解析 Kafka 上 {@code shiyu.domain-events.v1} 主题的用量事件载荷。
 *
 * <p>投递侧写出的信封 JSON 顶层带 {@code eventType}（outbox 落行时注入）；
 * 同一主题上还有 Agent 执行 / 审计等其他领域事件，解析前先探查类型：信封带
 * {@code eventType} 时以它为准，明确为其他类型的事件返回 {@code null} 由调用方
 * 跳过（各消费组独立处理自己的事件）。存量 payload 不带 {@code eventType} 时
 * 按形状判定：具备用量形状（{@code sourceType} 与 {@code sourceId}）按用量
 * 解析，具备审计（action+targetType）或 Agent 执行（executionId+agentId）形状
 * 的是其他域存量事件，返回 {@code null} 跳过而不是误判为残缺用量消息进死信；
 * 形状无法识别、或声明为用量事件但缺字段的消息抛错，交给消费端重试/死信，
 * 而不是当作非用量事件静默丢弃。
 */
final class UsageEventPayload {

    /** 用量事件的类型名，与 {@code UsageMeasurement.eventType()} 保持一致。 */
    private static final String USAGE_MEASURED_EVENT_TYPE = "governance.usage.measured";

    private UsageEventPayload() {}

    /**
     * 解析 Kafka 消息载荷为用量事件信封；非用量事件返回 {@code null}。
     *
     * @param payload Kafka 消息体（outbox 写出的信封 JSON）。
     * @return 用量事件信封；明确为其他类型的非用量事件返回 {@code null}。
     * @throws IllegalStateException 载荷为空或形状残缺，无法判定为其他事件时。
     */
    static DomainEventEnvelope<UsageMeasurement> parse(String payload) {
        if (payload == null || payload.isBlank()) {
            throw new IllegalStateException("Malformed usage event payload: payload is blank");
        }
        JsonNode root = JSONUtils.parseObject(payload, JsonNode.class);
        String eventType = root.path("eventType").asText(null);
        if (eventType != null && !USAGE_MEASURED_EVENT_TYPE.equals(eventType)) {
            return null;
        }
        JsonNode event = root.path("event");
        if (eventType == null && isAgentAuditShape(event)) {
            return null;
        }
        boolean hasSourceType = event.isObject() && event.hasNonNull("sourceType");
        boolean hasSourceId = event.isObject() && event.hasNonNull("sourceId");
        if (!hasSourceType || !hasSourceId) {
            throw new IllegalStateException(
                    "Malformed usage event payload: eventId="
                            + root.path("eventId").asText(null)
                            + ", eventType="
                            + eventType
                            + ", eventPresent="
                            + event.isObject()
                            + ", sourceTypePresent="
                            + hasSourceType
                            + ", sourceIdPresent="
                            + hasSourceId);
        }
        return JSONUtils.parseObject(
                payload, new TypeReference<DomainEventEnvelope<UsageMeasurement>>() {});
    }

    /**
     * 存量无 eventType 载荷是否为 Agent 执行 / 审计事件形状：审计看
     * action+targetType，执行事件看 executionId+agentId，与 agent 域消费端的
     * 形状推断保持一致。
     */
    private static boolean isAgentAuditShape(JsonNode event) {
        return event.isObject()
                && ((event.has("action") && event.has("targetType"))
                        || (event.has("executionId") && event.has("agentId")));
    }
}
