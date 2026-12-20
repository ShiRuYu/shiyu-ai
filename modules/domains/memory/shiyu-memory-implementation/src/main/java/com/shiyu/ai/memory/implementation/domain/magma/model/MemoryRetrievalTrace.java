package com.shiyu.ai.memory.implementation.domain.magma.model;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 记忆检索追踪记录：保存一次检索的锚点、图权重、扩展路径与过滤结果，
 * 供调试召回质量。集合字段构造时归一化为非空不可变拷贝。
 *
 * @param id 追踪标识
 * @param tenantId 所属租户，必填
 * @param namespace 检索的命名空间
 * @param queryText 原始查询文本
 * @param anchorEventIds 查询锚定的起始事件标识列表
 * @param graphWeights 各子图在融合打分中的权重
 * @param relationPaths 实际扩展走过的关系路径（每条为关系名序列）
 * @param filteredEventIds 被过滤掉的候选事件标识列表
 * @param resultEventIds 最终返回的事件标识列表，为空时默认等于锚点列表
 * @param createdAt 记录创建时间，为空时取当前时间
 */
public record MemoryRetrievalTrace(
        String id,
        TenantId tenantId,
        String namespace,
        String queryText,
        List<String> anchorEventIds,
        Map<GraphType, Double> graphWeights,
        List<List<String>> relationPaths,
        List<String> filteredEventIds,
        List<String> resultEventIds,
        Instant createdAt) {
    public MemoryRetrievalTrace(
            String id,
            TenantId tenantId,
            String namespace,
            String queryText,
            List<String> anchorEventIds,
            Instant createdAt) {
        this(
                id,
                tenantId,
                namespace,
                queryText,
                anchorEventIds,
                Map.of(),
                List.of(),
                List.of(),
                anchorEventIds,
                createdAt);
    }

    public MemoryRetrievalTrace {
        tenantId = Objects.requireNonNull(tenantId, "tenantId is required");
        anchorEventIds = anchorEventIds == null ? List.of() : List.copyOf(anchorEventIds);
        graphWeights = graphWeights == null ? Map.of() : Map.copyOf(graphWeights);
        relationPaths =
                relationPaths == null
                        ? List.of()
                        : relationPaths.stream()
                                .map(path -> path == null ? List.<String>of() : List.copyOf(path))
                                .toList();
        filteredEventIds = filteredEventIds == null ? List.of() : List.copyOf(filteredEventIds);
        resultEventIds = resultEventIds == null ? anchorEventIds : List.copyOf(resultEventIds);
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
