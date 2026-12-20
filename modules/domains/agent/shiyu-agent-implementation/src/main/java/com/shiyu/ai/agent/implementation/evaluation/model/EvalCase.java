package com.shiyu.ai.agent.implementation.evaluation.model;

import java.time.Instant;
import java.util.Map;

/**
 * 评估数据集中的一条用例：给定输入，期望输出（或判定依据）供指标打分比对。
 *
 * @param id 用例标识，非空
 * @param datasetId 所属数据集标识，非空
 * @param tenantId 所属租户，必须为正
 * @param input 用例输入（发给被评应用的提示），非空
 * @param expected 期望输出，为 null 时归一为空串（无期望的指标可不填）
 * @param metadata 附加元数据（如期望引用、预算），为 null 时归一为空 Map
 * @param createdAt 创建时间，为 null 时取当前时刻
 */
public record EvalCase(
        String id,
        String datasetId,
        long tenantId,
        String input,
        String expected,
        Map<String, Object> metadata,
        Instant createdAt) {
    public EvalCase {
        if (id == null || id.isBlank() || datasetId == null || datasetId.isBlank() || tenantId <= 0)
            throw new IllegalArgumentException("evaluation case identity is required");
        if (input == null || input.isBlank())
            throw new IllegalArgumentException("evaluation input is required");
        expected = expected == null ? "" : expected;
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
