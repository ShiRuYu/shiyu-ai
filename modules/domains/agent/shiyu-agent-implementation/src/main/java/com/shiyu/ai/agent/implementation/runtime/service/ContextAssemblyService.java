package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.agent.contract.runtime.*;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/**
 * 上下文组装：聚合各检索提供方的结果，经可读策略过滤后按分数降序取 topK，
 * 并生成包含入选来源的检索追踪记录。
 */
@Service
public class ContextAssemblyService implements ContextAssemblyPort {
    /** 上下文检索提供方集合。 */
    private final List<ContextRetrievalPort> providers;
    /** 条目可读判定策略。 */
    private final ContextPolicy policy;

    /**
     * 注入检索提供方与可读策略。
     *
     * @param providers 检索提供方，为空时按空集合处理
     * @param policy 可读策略，为空时使用 DefaultContextPolicy
     */
    @Autowired
    public ContextAssemblyService(List<ContextRetrievalPort> providers, ContextPolicy policy) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
        this.policy = policy == null ? new DefaultContextPolicy() : policy;
    }

    /**
     * 汇总所有 provider 对同一 query 的结果，过滤不可读条目，
     * 按 score 降序截取 topK。
     *
     * @param query 检索文本、租户、命名空间与 topK
     * @return 入选条目及追踪记录（追踪含入选条目的来源标识列表）
     */
    public ContextAssemblyPort.ContextResult retrieve(ContextQuery query) {
        List<ContextItem> items =
                providers.stream()
                        .flatMap(provider -> provider.retrieve(query).stream())
                        .filter(item -> policy.canRead(item, query))
                        .sorted(Comparator.comparingDouble(ContextItem::score).reversed())
                        .limit(query.topK())
                        .toList();
        return new ContextAssemblyPort.ContextResult(
                items,
                new ContextTrace(
                        Ids.hyphenated(),
                        query.tenantId(),
                        query.text(),
                        items.stream().map(ContextItem::sourceId).toList(),
                        query.namespace(),
                        Instant.now()));
    }
}
