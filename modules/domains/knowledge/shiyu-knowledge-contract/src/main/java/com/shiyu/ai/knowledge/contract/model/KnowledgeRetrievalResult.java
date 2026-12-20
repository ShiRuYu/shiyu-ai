package com.shiyu.ai.knowledge.contract.model;

import java.util.List;

/**
 * 知识检索结果：命中、引用与拼好的上下文文本一并返回，RAG 节点直接取 context 注入提示词。
 * 集合与 context 构造时归一化为非空。
 *
 * @param success 检索是否成功执行；无命中也算成功，hits 为空
 * @param hits 命中列表，按相关性降序
 * @param citations 与命中对应的引用溯源列表
 * @param context 由命中拼装的上下文文本，无命中时为空串
 * @param errorMessage 失败原因，成功时为 null
 */
public record KnowledgeRetrievalResult(
        boolean success,
        List<KnowledgeRetrievalHit> hits,
        List<KnowledgeCitation> citations,
        String context,
        String errorMessage) {
    public KnowledgeRetrievalResult {
        hits = hits == null ? List.of() : List.copyOf(hits);
        citations = citations == null ? List.of() : List.copyOf(citations);
        context = context == null ? "" : context;
    }

    public static KnowledgeRetrievalResult failure(String message) {
        return new KnowledgeRetrievalResult(false, List.of(), List.of(), "", message);
    }
}
