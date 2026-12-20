package com.shiyu.ai.agent.implementation.evaluation.model;

import java.time.Instant;

/**
 * 评估数据集：一组评估用例的容器，按租户与属主隔离。
 *
 * @param id 数据集标识，非空
 * @param tenantId 所属租户，必须为正
 * @param ownerUserId 创建用户，必须为正
 * @param name 数据集名称，非空
 * @param description 数据集说明，可为 null
 * @param createdAt 创建时间，为 null 时取当前时刻
 */
public record EvalDataset(
        String id,
        long tenantId,
        long ownerUserId,
        String name,
        String description,
        Instant createdAt) {
    public EvalDataset {
        if (id == null || id.isBlank() || tenantId <= 0 || ownerUserId <= 0)
            throw new IllegalArgumentException("dataset identity is required");
        if (name == null || name.isBlank())
            throw new IllegalArgumentException("dataset name is required");
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
