package com.shiyu.ai.memory.contract.model;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * 记忆事件：记忆图的基本节点，摄入后按确认策略决定状态。
 * confidence 与 importance 构造时钳制到 [0,1]，attributes 归一化为非空 Map。
 *
 * @param id 事件标识，必填非空
 * @param tenantId 所属租户，必填
 * @param namespace 命名空间，必填非空
 * @param subjectType 主体类型
 * @param subjectId 主体标识
 * @param eventType 事件类型，必填非空
 * @param content 事件内容文本，必填非空
 * @param occurredAt 事件发生时间
 * @param sourceType 来源类型，可空
 * @param sourceId 来源记录标识，可空
 * @param attributes 扩展属性，为空时归一化为空 Map
 * @param confidence 置信度，钳制到 [0,1]
 * @param importance 重要度，钳制到 [0,1]
 * @param status 事件状态（待确认/生效等），必填
 * @param confirmationPolicy 摄入时采用的确认策略，必填
 * @param createdAt 创建时间
 * @param updatedAt 最后更新时间
 */
public record MemoryEvent(
        String id,
        TenantId tenantId,
        String namespace,
        String subjectType,
        String subjectId,
        String eventType,
        String content,
        Instant occurredAt,
        String sourceType,
        String sourceId,
        Map<String, Object> attributes,
        double confidence,
        double importance,
        MemoryEventStatus status,
        ConfirmationPolicy confirmationPolicy,
        Instant createdAt,
        Instant updatedAt) {
    public MemoryEvent {
        tenantId = Objects.requireNonNull(tenantId, "tenantId is required");
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("memory event id is required");
        if (namespace == null || namespace.isBlank())
            throw new IllegalArgumentException("namespace is required");
        if (eventType == null || eventType.isBlank())
            throw new IllegalArgumentException("eventType is required");
        if (content == null || content.isBlank())
            throw new IllegalArgumentException("content is required");
        if (status == null || confirmationPolicy == null)
            throw new IllegalArgumentException("event policy is required");
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
        confidence = clamp(confidence);
        importance = clamp(importance);
    }

    private static double clamp(double value) {
        return Math.max(0.0d, Math.min(1.0d, value));
    }
}
