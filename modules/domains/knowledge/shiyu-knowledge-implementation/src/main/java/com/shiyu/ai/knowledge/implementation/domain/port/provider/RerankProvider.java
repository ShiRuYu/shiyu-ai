package com.shiyu.ai.knowledge.implementation.domain.port.provider;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 检索重排端口：按与查询的相关性对候选片段重新排序；
 * 每个实现以 profile 标识自己，知识空间按 rerankProfile 选用。
 */
public interface RerankProvider {
    /**
     * 返回本实现所服务的重排配置档案标识，与空间的 rerankProfile 对应。
     *
     * @return 配置档案标识，如 platform
     */
    String profile();

    /**
     * 按查询相关性返回候选片段在原列表中的索引，供调用方重排检索结果。
     *
     * @param tenantId 本次重排请求所属租户
     * @param query 用于评价片段相关性的查询文本
     * @param candidates 待排序的候选片段文本列表
     * @param topK 期望保留的最高相关片段数量
     * @return 按相关性从高到低排列的候选索引
     */
    List<Integer> rerank(TenantId tenantId, String query, List<String> candidates, int topK);
}
