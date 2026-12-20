package com.shiyu.ai.knowledge.implementation.infrastructure.index.port;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 全文索引端口：在指定租户、空间与索引版本上按关键词召回知识块；实现为嵌入式 Lucene
 * （中文分词、BM25 打分），命中带高亮片段。
 */
public interface FullTextIndex {

    /**
     * 在指定索引版本上做全文召回，按 BM25 分数降序返回。
     *
     * @param tenantId 索引所属租户标识
     * @param spaceId 知识空间标识
     * @param version 索引版本号，定位该版本的全文索引
     * @param query 检索文本
     * @param topK 最多返回条数
     * @return 命中列表，含知识块标识、文档标识、BM25 分数与高亮片段；无命中时为空列表
     */
    List<FullTextHit> search(TenantId tenantId, Long spaceId, Long version, String query, int topK);

    /**
     * 全文命中：知识块标识、所属文档标识、BM25 分数与高亮片段。
     */
    record FullTextHit(Long chunkId, Long documentId, float score, String highlight) {}
}
