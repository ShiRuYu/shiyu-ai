package com.shiyu.ai.knowledge.implementation.infrastructure.index.service;

import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.FullTextIndex;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.VectorIndex;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 提供 知识 索引 的查询、创建、更新及调用服务，协调业务变更和领域协作。
 */
public interface KnowledgeIndexService extends FullTextIndex, VectorIndex {

    /**
     * 执行 知识 索引 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param spaceId 用于定位space的标识。
     * @return 返回 知识 索引 相关操作生成的结果数据。
     */
    long rebuild(TenantId tenantId, Long spaceId);

    /** 使用调用方持有的持久化隔离版本重建索引。 */
    default long rebuild(TenantId tenantId, Long spaceId, long fencingVersion) {
        return rebuild(tenantId, spaceId);
    }

    /** 为持久化工作任务重建索引，通过隔离校验避免激活与取消并发冲突。 */
    default long rebuild(
            TenantId tenantId,
            Long spaceId,
            long fencingVersion,
            Long jobId,
            Long jobLockVersion) {
        return rebuild(tenantId, spaceId, fencingVersion);
    }

    /** 在调用方仍持有持久化任务和空间租约时重建索引。 */
    default long rebuild(
            TenantId tenantId,
            Long spaceId,
            long fencingVersion,
            Long jobId,
            Long jobLockVersion,
            java.util.function.BooleanSupplier leaseIsCurrent) {
        if (!leaseIsCurrent.getAsBoolean()) {
            throw new IllegalStateException("Index rebuild lease was lost");
        }
        return rebuild(tenantId, spaceId, fencingVersion, jobId, jobLockVersion);
    }

    /**
     * 执行 知识 索引 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param spaceId 用于定位space的标识。
     * @param query 用于筛选目标数据的查询条件。
     * @param topK 用于完成本次业务处理的 topK 参数。
     * @param rerank 用于完成本次业务处理的 rerank 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    default List<HybridHit> hybridSearch(
            TenantId tenantId, Long spaceId, String query, int topK, boolean rerank) {
        return hybridSearch(tenantId, spaceId, query, RetrievalMode.HYBRID, topK, 0D, rerank);
    }

    /**
     * 在指定知识空间的索引上按检索模式查询知识块。
     *
     * @param tenantId 索引所属租户标识
     * @param spaceId 知识空间标识
     * @param query 检索文本
     * @param mode 检索模式：{@code KEYWORD} 全文、{@code VECTOR} 向量、{@code HYBRID} 两路融合；
     *     为 {@code null} 时由实现按 {@code HYBRID} 处理
     * @param topK 期望返回条数
     * @param threshold 最低相关性分数
     * @param rerank 是否对融合候选做重排
     * @return 按相关性排序的命中列表；无命中或索引不可用时返回空列表
     */
    List<HybridHit> hybridSearch(
            TenantId tenantId,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank);

    /**
     * 以操作者所属租户的身份在指定知识空间的索引上查询知识块。
     *
     * @param actor 操作者上下文，提供租户身份；为 {@code null} 时抛 {@link IllegalArgumentException}
     * @param spaceId 知识空间标识
     * @param query 检索文本
     * @param mode 检索模式：{@code KEYWORD} 全文、{@code VECTOR} 向量、{@code HYBRID} 两路融合；
     *     为 {@code null} 时由实现按 {@code HYBRID} 处理
     * @param topK 期望返回条数
     * @param threshold 最低相关性分数
     * @param rerank 是否对融合候选做重排
     * @return 按相关性排序的命中列表；无命中或索引不可用时返回空列表
     */
    default List<HybridHit> hybridSearch(
            ActorContext actor,
            Long spaceId,
            String query,
            RetrievalMode mode,
            int topK,
            double threshold,
            boolean rerank) {
        if (actor == null) {
            throw new IllegalArgumentException("actor is required");
        }
        return hybridSearch(actor.tenantId(), spaceId, query, mode, topK, threshold, rerank);
    }

    /**
     * 封装 Hybrid Hit 相关的不可变数据及其字段约束。
     */
    record HybridHit(
            Long chunkId,
            Long documentId,
            String content,
            String highlight,
            double bm25Score,
            double vectorScore,
            double rrfScore,
            double rerankScore) {}
}
