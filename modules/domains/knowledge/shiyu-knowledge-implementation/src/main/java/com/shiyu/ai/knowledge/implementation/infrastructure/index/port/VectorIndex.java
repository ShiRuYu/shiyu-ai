package com.shiyu.ai.knowledge.implementation.infrastructure.index.port;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 向量索引端口：在指定租户、空间与索引版本上按查询向量做近邻召回；实现为嵌入式向量存储，
 * 命中只带知识块标识与相似度分数，正文由上层回表补齐。
 */
public interface VectorIndex {

    /**
     * 在指定索引版本上做向量近邻召回，按相似度降序返回。
     *
     * @param tenantId 索引所属租户标识
     * @param spaceId 知识空间标识
     * @param version 索引版本号，定位该版本的向量命名空间
     * @param queryVector 查询文本的嵌入向量，维度须与建索引时一致
     * @param topK 最多返回条数
     * @return 命中列表，含知识块标识与相似度分数；无命中时为空列表
     */
    List<VectorHit> search(
            TenantId tenantId, Long spaceId, Long version, float[] queryVector, int topK);

    /**
     * 向量命中：知识块标识与相似度分数。
     */
    record VectorHit(Long chunkId, double score) {}
}
