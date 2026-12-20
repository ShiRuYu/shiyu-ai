package com.shiyu.ai.memory.contract.model;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Map;

/**
 * 记忆摄入命令：把一条事件写入 MAGMA 记忆图。必填字段构造时校验，
 * 缺失直接抛 IllegalArgumentException；occurredAt 与 confirmationPolicy 有默认值。
 *
 * @param tenantId 所属租户，必填
 * @param namespace 命名空间，隔离不同记忆域，必填非空
 * @param subjectType 主体类型，如 user、student，必填非空
 * @param subjectId 主体标识，必填非空
 * @param eventType 事件类型，必填非空
 * @param content 事件内容文本，必填非空
 * @param occurredAt 事件发生时间，为空时取当前时间
 * @param sourceType 来源类型，如 conversation、manual，可空
 * @param sourceId 来源记录标识，可空
 * @param attributes 扩展属性，为空时归一化为空 Map；因果指向等约定键放这里
 * @param confidence 置信度，AUTO 确认策略下决定直接生效还是待确认
 * @param importance 重要度，影响检索排序权重
 * @param confirmationPolicy 确认策略，为空时默认 REQUIRED（先待确认）
 */
public record IngestMemoryCommand(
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
        ConfirmationPolicy confirmationPolicy) {
    public IngestMemoryCommand {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        if (namespace == null || namespace.isBlank())
            throw new IllegalArgumentException("namespace is required");
        if (subjectType == null || subjectType.isBlank())
            throw new IllegalArgumentException("subjectType is required");
        if (subjectId == null || subjectId.isBlank())
            throw new IllegalArgumentException("subjectId is required");
        if (eventType == null || eventType.isBlank())
            throw new IllegalArgumentException("eventType is required");
        if (content == null || content.isBlank())
            throw new IllegalArgumentException("content is required");
        if (occurredAt == null) occurredAt = Instant.now();
        if (confirmationPolicy == null) confirmationPolicy = ConfirmationPolicy.REQUIRED;
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }
}
