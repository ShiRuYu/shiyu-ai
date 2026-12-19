package com.shiyu.ai.memory.contract.model;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Objects;

/**
 * 封装 记忆 相关的不可变数据及其字段约束。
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
