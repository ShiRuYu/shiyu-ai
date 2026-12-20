package com.shiyu.ai.memory.contract.model;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Set;

/**
 * 一次记忆检索的完整条件与预算。租户、命名空间与查询文本必填；
 * graphTypes 为空时默认四种图全选；maxDepth 默认 2、上限 8，maxNodes 默认 20、
 * 上限 200，maxTokens 默认 2000、上限 16000（非正取默认、超限截断）；
 * intent 为空时按查询文本推断。
 */
public record MemoryQuery(
        TenantId tenantId,
        String namespace,
        String subjectType,
        String subjectId,
        String text,
        Set<GraphType> graphTypes,
        Instant from,
        Instant to,
        int maxDepth,
        int maxNodes,
        int maxTokens,
        MemoryQueryIntent intent) {
    /**
     * 不带意图的便捷构造：意图由 {@link MemoryQueryIntent#infer(String)} 从查询文本
     * 推断，其余校验与预算归一化同主构造器。
     *
     * @param tenantId 检索所属租户，只查该租户的事件
     * @param namespace 记忆命名空间，只查该命名空间
     * @param subjectType 主体类型（如 USER、STUDENT）；为空表示不限类型
     * @param subjectId 主体标识；同时作为请求方标识参与可读性判定，
     *                  为空时默认访问策略下无事件可读
     * @param text 查询文本，用于语义召回与关键词命中，不能为空
     * @param graphTypes 允许扩展的关系图类型；为空默认 TEMPORAL、SEMANTIC、CAUSAL、ENTITY 全选
     * @param from 发生时间下界（含）；为 null 表示不限
     * @param to 发生时间上界（含）；为 null 表示不限
     * @param maxDepth 图扩展最大跳数；非正取 2，上限 8
     * @param maxNodes 最多返回的节点数；非正取 20，上限 200
     * @param maxTokens 返回内容的 token 预算；非正取 2000，上限 16000
     */
    public MemoryQuery(
            TenantId tenantId,
            String namespace,
            String subjectType,
            String subjectId,
            String text,
            Set<GraphType> graphTypes,
            Instant from,
            Instant to,
            int maxDepth,
            int maxNodes,
            int maxTokens) {
        this(
                tenantId,
                namespace,
                subjectType,
                subjectId,
                text,
                graphTypes,
                from,
                to,
                maxDepth,
                maxNodes,
                maxTokens,
                MemoryQueryIntent.infer(text));
    }

    public MemoryQuery {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        if (text == null || text.isBlank())
            throw new IllegalArgumentException("query text is required");
        if (namespace == null || namespace.isBlank())
            throw new IllegalArgumentException("namespace is required");
        graphTypes =
                graphTypes == null || graphTypes.isEmpty()
                        ? Set.of(
                                GraphType.SEMANTIC,
                                GraphType.TEMPORAL,
                                GraphType.ENTITY,
                                GraphType.CAUSAL)
                        : Set.copyOf(graphTypes);
        maxDepth = maxDepth <= 0 ? 2 : Math.min(maxDepth, 8);
        maxNodes = maxNodes <= 0 ? 20 : Math.min(maxNodes, 200);
        maxTokens = maxTokens <= 0 ? 2000 : Math.min(maxTokens, 16000);
        intent = intent == null ? MemoryQueryIntent.infer(text) : intent;
    }
}
