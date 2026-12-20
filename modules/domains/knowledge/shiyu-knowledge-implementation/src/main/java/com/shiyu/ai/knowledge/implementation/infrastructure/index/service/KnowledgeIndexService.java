package com.shiyu.ai.knowledge.implementation.infrastructure.index.service;

import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.FullTextIndex;
import com.shiyu.ai.knowledge.implementation.infrastructure.index.port.VectorIndex;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.model.RetrievalMode;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 知识索引服务：同时提供全文与向量两路召回（继承两个索引端口）、整空间索引重建，
 * 以及在空间当前激活版本上的混合检索（全文与向量两路 RRF 融合，可选重排）。
 */
public interface KnowledgeIndexService extends FullTextIndex, VectorIndex {

    /**
     * 重建指定空间的全文与向量索引并激活新版本：以空间内全部知识块在暂存目录建索引，
     * 校验通过后切换激活版本，旧版本按回滚保留数清理。
     *
     * @param tenantId 空间所属租户标识
     * @param spaceId 知识空间标识
     * @return 新激活的索引版本号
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
     * 以混合模式检索指定空间当前激活版本的索引：全文与向量两路召回后 RRF 融合，
     * 不设分数阈值；等价于模式取 {@code HYBRID}、阈值取 0 的完整重载。
     *
     * @param tenantId 索引所属租户标识
     * @param spaceId 知识空间标识
     * @param query 检索文本
     * @param topK 期望返回条数
     * @param rerank 是否对融合候选做重排
     * @return 按融合（或重排）顺序排列的命中列表；无命中或索引不可用时为空列表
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
     * 混合检索命中：知识块与文档标识、正文、高亮片段，以及 BM25、向量相似度、RRF 融合与重排四路分数
     * （未参与召回的一路为 0，未重排时重排分数为 0）。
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
