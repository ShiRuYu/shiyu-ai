package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.List;

/**
 * 一次上下文检索的审计轨迹：记录查了什么、召回了哪些片段、用了什么策略，
 * 供事后追溯某次回答的上下文来源。
 *
 * @param id 轨迹标识，可为 null（落库时生成）
 * @param tenantId 所属租户，非空
 * @param query 查询文本原文
 * @param itemIds 实际注入的片段标识列表，为 null 时归一为空列表
 * @param policy 使用的访问/召回策略标识，可为 null
 * @param createdAt 检索时间，为 null 时取当前时刻
 */
public record ContextTrace(
        String id,
        TenantId tenantId,
        String query,
        List<String> itemIds,
        String policy,
        Instant createdAt) {
    public ContextTrace {
        if (tenantId == null) throw new IllegalArgumentException("tenant is required");
        itemIds = itemIds == null ? List.of() : List.copyOf(itemIds);
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
