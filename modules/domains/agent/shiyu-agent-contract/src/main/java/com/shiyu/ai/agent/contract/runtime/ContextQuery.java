package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.util.Map;

/**
 * 上下文检索请求：按文本在指定命名空间召回片段，租户与属主决定可见范围，
 * 结果条数封顶防一次注入过多上下文。
 *
 * @param tenantId 查询所属租户，非空
 * @param ownerUserId 查询属主，非空，只召回其有权访问的内容
 * @param namespace 命名空间（如知识空间/记忆命名空间），可为 null 表示默认范围
 * @param text 查询文本，非空
 * @param topK 期望返回条数，非正归一为 5，上限 50
 * @param filters 附加过滤条件键值对，为 null 时归一为空 Map
 */
public record ContextQuery(
        TenantId tenantId,
        UserId ownerUserId,
        String namespace,
        String text,
        int topK,
        Map<String, String> filters) {
    public ContextQuery {
        if (tenantId == null || ownerUserId == null)
            throw new IllegalArgumentException("tenant and owner are required");
        if (text == null || text.isBlank())
            throw new IllegalArgumentException("context query is required");
        topK = topK <= 0 ? 5 : Math.min(topK, 50);
        filters = filters == null ? Map.of() : Map.copyOf(filters);
    }
}
