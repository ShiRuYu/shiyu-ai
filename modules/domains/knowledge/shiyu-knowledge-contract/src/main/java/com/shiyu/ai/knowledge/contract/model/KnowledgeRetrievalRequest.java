package com.shiyu.ai.knowledge.contract.model;

import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;
import java.util.Set;

/**
 * 知识检索请求。构造时做归一化：集合防御性拷贝、空值填默认值，
 * 因此各字段传 null 均合法。
 *
 * @param accessContext 操作者上下文，决定租户隔离与空间可见范围
 * @param spaceIds 限定检索的知识空间，空表示操作者可见的全部空间
 * @param sourceTypes 来源类型集合，空时默认文档 + 知识点条目两类都查
 * @param retrievalMode 检索模式，空时默认 HYBRID（向量 + 全文 RRF 融合）
 * @param query 查询文本
 * @param candidateTopK 融合前每路候选召回数，空时默认 20
 * @param topK 最终返回条数，空时默认 5
 * @param scoreThreshold 最低相关性分数门槛，空时默认 0（不过滤）
 * @param enableRerank 是否对融合候选做重排，空时默认开启
 */
public record KnowledgeRetrievalRequest(
        ActorContext accessContext,
        List<Long> spaceIds,
        Set<KnowledgeSourceType> sourceTypes,
        RetrievalMode retrievalMode,
        String query,
        Integer candidateTopK,
        Integer topK,
        Double scoreThreshold,
        Boolean enableRerank) {
    public KnowledgeRetrievalRequest {
        spaceIds = spaceIds == null ? List.of() : List.copyOf(spaceIds);
        sourceTypes =
                sourceTypes == null || sourceTypes.isEmpty()
                        ? Set.of(KnowledgeSourceType.DOCUMENT, KnowledgeSourceType.KNOWLEDGE_ENTRY)
                        : Set.copyOf(sourceTypes);
        retrievalMode = retrievalMode == null ? RetrievalMode.HYBRID : retrievalMode;
        candidateTopK = candidateTopK == null ? 20 : candidateTopK;
        topK = topK == null ? 5 : topK;
        scoreThreshold = scoreThreshold == null ? 0D : scoreThreshold;
        enableRerank = enableRerank == null || enableRerank;
    }
}
