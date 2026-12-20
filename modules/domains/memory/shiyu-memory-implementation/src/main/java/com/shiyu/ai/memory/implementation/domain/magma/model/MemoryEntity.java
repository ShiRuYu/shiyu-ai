package com.shiyu.ai.memory.implementation.domain.magma.model;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

import java.util.Map;
import java.util.Objects;

/**
 * 记忆图实体节点：事件中抽取的人、物、概念等，靠 externalRef 与外部系统对齐。
 *
 * @param id 实体标识，必填非空
 * @param tenantId 所属租户，必填
 * @param entityType 实体类型，必填非空
 * @param externalRef 外部引用标识（同一实体的归并键），必填非空
 * @param displayName 展示名称
 * @param normalizedName 归一化名称，供同名实体匹配
 * @param attributes 扩展属性，为空时归一化为空 Map
 * @param active 是否生效；失效实体保留记录但不参与检索
 */
public record MemoryEntity(
        String id,
        TenantId tenantId,
        String entityType,
        String externalRef,
        String displayName,
        String normalizedName,
        Map<String, Object> attributes,
        boolean active) {
    public MemoryEntity {
        tenantId = Objects.requireNonNull(tenantId, "tenantId is required");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("entity id is required");
        if (entityType == null || entityType.isBlank())
            throw new IllegalArgumentException("entityType is required");
        if (externalRef == null || externalRef.isBlank())
            throw new IllegalArgumentException("externalRef is required");
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }
}
