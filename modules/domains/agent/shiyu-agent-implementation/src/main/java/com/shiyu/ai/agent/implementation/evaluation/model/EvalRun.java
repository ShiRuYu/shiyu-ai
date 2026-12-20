package com.shiyu.ai.agent.implementation.evaluation.model;

import java.time.Instant;
import java.util.List;

/**
 * 一次评估运行：对某个应用版本跑完数据集全部用例后的汇总结果，
 * passRate 只统计已打分用例（数据不足不可用的用例不进分母）。
 *
 * @param id 运行标识，非空
 * @param datasetId 数据集标识，非空
 * @param tenantId 所属租户，必须为正
 * @param ownerUserId 发起用户，必须为正
 * @param appVersionId 被评应用版本标识，可为 null
 * @param metric 评估指标，为 null 时归一为 EXACT_MATCH
 * @param status 运行状态，为 null 时归一为 "CREATED"
 * @param passRate 通过率（0~1），仅已打分用例计入
 * @param results 逐用例结果，为 null 时归一为空列表
 * @param createdAt 创建时间，为 null 时取当前时刻
 * @param completedAt 完成时间，未完成为 null
 */
public record EvalRun(
        String id,
        String datasetId,
        long tenantId,
        long ownerUserId,
        String appVersionId,
        EvalMetric metric,
        String status,
        double passRate,
        List<EvalResult> results,
        Instant createdAt,
        Instant completedAt) {
    public EvalRun {
        if (id == null
                || id.isBlank()
                || datasetId == null
                || datasetId.isBlank()
                || tenantId <= 0
                || ownerUserId <= 0)
            throw new IllegalArgumentException("evaluation run identity is required");
        metric = metric == null ? EvalMetric.EXACT_MATCH : metric;
        status = status == null ? "CREATED" : status;
        results = results == null ? List.of() : List.copyOf(results);
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
