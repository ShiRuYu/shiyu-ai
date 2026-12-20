package com.shiyu.ai.knowledge.contract.model;

/**
 * 单条检索命中：分块内容加四路分数，融合排序以 rrfScore 为准、
 * 启用重排时以 rerankScore 为准；未参与某一路时该路分数为 0。
 * 标识字段按来源可空（知识点条目无 documentId/chunkId）。
 *
 * @param spaceId 所属知识空间标识
 * @param knowledgeId 命中的知识点标识
 * @param documentId 来源文档标识
 * @param documentVersionId 来源文档版本标识
 * @param chunkId 来源分块标识
 * @param title 文档或知识点标题
 * @param content 分块正文
 * @param highlight 关键词高亮片段，无高亮时可空
 * @param pageNumber 原文页码，无分页概念时可空
 * @param sectionPath 章节路径，无章节结构时可空
 * @param bm25Score 全文 BM25 分数，无上界
 * @param vectorScore 向量相似度分数
 * @param rrfScore RRF 融合分，两路按名次累加
 * @param rerankScore 重排模型分数，未重排时为 0
 */
public record KnowledgeRetrievalHit(
        Long spaceId,
        Long knowledgeId,
        Long documentId,
        Long documentVersionId,
        Long chunkId,
        String title,
        String content,
        String highlight,
        Integer pageNumber,
        String sectionPath,
        double bm25Score,
        double vectorScore,
        double rrfScore,
        double rerankScore) {}
