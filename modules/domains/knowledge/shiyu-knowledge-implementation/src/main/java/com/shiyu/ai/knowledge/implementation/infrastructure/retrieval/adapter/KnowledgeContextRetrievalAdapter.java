package com.shiyu.ai.knowledge.implementation.infrastructure.retrieval.adapter;

import com.shiyu.ai.agent.contract.runtime.ContextCitation;
import com.shiyu.ai.agent.contract.runtime.ContextItem;
import com.shiyu.ai.agent.contract.runtime.ContextQuery;
import com.shiyu.ai.agent.contract.runtime.ContextRetrievalPort;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRetrievalService;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalRequest;
import com.shiyu.ai.knowledge.contract.model.KnowledgeRetrievalResult;

import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 上下文检索适配器：把 Agent 运行时 {@code ContextRetrievalPort} 的通用查询翻译成知识域
 * 检索请求——只响应命名空间为空、{@code knowledge} 或 {@code rag} 的查询，空间范围取过滤条件
 * {@code spaceIds}（逗号分隔），候选数放大为 {@code max(topK*4, 20)} 并开启重排；命中再映射为
 * {@code KNOWLEDGE_CHUNK} 上下文项，分数优先取重排分、否则取 RRF 分，附标题/章节引用与
 * 空间、文档、版本标签。
 */
@Component
public class KnowledgeContextRetrievalAdapter implements ContextRetrievalPort {
    /**
     * 知识检索服务：实际执行跨空间召回与融合，本类只做查询与结果的形态翻译。
     */
    private final KnowledgeRetrievalService retrieval;

    /**
     * 注入知识检索服务作为委托对象。
     *
     * @param retrieval 知识域检索服务
     */
    public KnowledgeContextRetrievalAdapter(KnowledgeRetrievalService retrieval) {
        this.retrieval = retrieval;
    }

    /**
     * 翻译并执行一次上下文检索：命名空间不是空/{@code knowledge}/{@code rag} 时直接返回空列表；
     * {@code spaceIds} 过滤条件非数字时抛 {@link IllegalArgumentException}；操作者身份由查询的租户与
     * 属主用户构造，阈值取 0 且开启重排。
     *
     * @param query 通用上下文查询：命名空间、文本、topK 与过滤条件
     * @return 上下文项列表，含正文、分数、引用与空间/文档/版本标签；命名空间不匹配时为空列表
     */
    @Override
    public List<ContextItem> retrieve(ContextQuery query) {
        if (query.namespace() != null
                && !query.namespace().isBlank()
                && !"knowledge".equalsIgnoreCase(query.namespace())
                && !"rag".equalsIgnoreCase(query.namespace())) return List.of();
        List<Long> spaces;
        try {
            spaces =
                    query.filters().getOrDefault("spaceIds", "").isBlank()
                            ? List.of()
                            : Arrays.stream(query.filters().get("spaceIds").split(","))
                                    .map(String::trim)
                                    .map(Long::valueOf)
                                    .toList();
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("spaceIds must be numeric", ex);
        }
        KnowledgeRetrievalResult result =
                retrieval.retrieve(
                        new KnowledgeRetrievalRequest(
                                new ActorContext(query.tenantId(), query.ownerUserId(), false),
                                spaces,
                                null,
                                null,
                                query.text(),
                                Math.max(query.topK() * 4, 20),
                                query.topK(),
                                0D,
                                true));
        return result.hits().stream()
                .map(
                        hit ->
                                new ContextItem(
                                        "KNOWLEDGE_CHUNK",
                                        String.valueOf(hit.chunkId()),
                                        String.valueOf(hit.documentVersionId()),
                                        hit.content(),
                                        hit.rerankScore() > 0 ? hit.rerankScore() : hit.rrfScore(),
                                        new ContextCitation(
                                                hit.title(), null, hit.sectionPath(), null),
                                        List.of(
                                                "space:" + hit.spaceId(),
                                                "document:" + hit.documentId(),
                                                "version:" + hit.documentVersionId()),
                                        "knowledge-access",
                                        0,
                                        null))
                .toList();
    }
}
