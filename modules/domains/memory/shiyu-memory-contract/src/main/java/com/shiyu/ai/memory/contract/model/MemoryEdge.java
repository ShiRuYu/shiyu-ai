package com.shiyu.ai.memory.contract.model;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Objects;

/**
 * 记忆图边：连接两个节点（事件或实体）的带权关系。weight 与 confidence
 * 构造时钳制到 [0,1]；标识、节点、图类型、关系类型、来源必填。
 *
 * @param id 边标识，必填非空
 * @param tenantId 所属租户，必填
 * @param sourceNodeId 起点节点标识，必填
 * @param targetNodeId 终点节点标识，必填
 * @param graphType 所属子图类型（时序/因果/语义等），必填
 * @param relationType 关系类型，必填
 * @param directed 是否有向；无向边检索时双向可达
 * @param weight 边权重，钳制到 [0,1]，影响路径扩展优先级
 * @param confidence 关系置信度，钳制到 [0,1]
 * @param origin 边来源（摄入推导/人工标注等），必填
 * @param evidenceSource 证据来源说明，可空
 * @param active 是否生效；失效边保留记录但不参与检索
 * @param createdAt 创建时间
 */
public record MemoryEdge(
        String id,
        TenantId tenantId,
        String sourceNodeId,
        String targetNodeId,
        GraphType graphType,
        MemoryRelationType relationType,
        boolean directed,
        double weight,
        double confidence,
        EdgeOrigin origin,
        String evidenceSource,
        boolean active,
        Instant createdAt) {
    public MemoryEdge {
        tenantId = Objects.requireNonNull(tenantId, "tenantId is required");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("edge id is required");
        if (sourceNodeId == null || targetNodeId == null)
            throw new IllegalArgumentException("edge nodes are required");
        if (graphType == null || origin == null || relationType == null)
            throw new IllegalArgumentException("edge type is required");
        weight = clamp(weight);
        confidence = clamp(confidence);
    }

    private static double clamp(double value) {
        return Math.max(0.0d, Math.min(1.0d, value));
    }
}
