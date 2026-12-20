package com.shiyu.ai.memory.implementation.domain.magma.adapter;

import com.shiyu.ai.agent.contract.runtime.ContextCitation;
import com.shiyu.ai.agent.contract.runtime.ContextItem;
import com.shiyu.ai.agent.contract.runtime.ContextQuery;
import com.shiyu.ai.agent.contract.runtime.ContextRetrievalPort;
import com.shiyu.ai.memory.contract.api.MemoryQueryPort;
import com.shiyu.ai.memory.contract.model.*;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 把 MAGMA 记忆检索适配为 Agent 上下文召回：将 ContextQuery 转成 MemoryQuery，
 * 再把记忆路径转成 ContextItem。仅响应 memory、magma 命名空间。
 */
@Component
public class MagmaContextRetrievalAdapter implements ContextRetrievalPort {
    /**
     * 记忆检索端口，实际召回与图扩展由其实现完成。
     */
    private final MemoryQueryPort memory;

    /**
     * 注入记忆检索端口。
     *
     * @param memory 记忆检索端口
     */
    public MagmaContextRetrievalAdapter(MemoryQueryPort memory) {
        this.memory = memory;
    }

    /**
     * 命名空间为空或不是 memory、magma（大小写不敏感）时直接返回空；filters 缺
     * subjectType、subjectId 任一也返回空——记忆按主体隔离，无主体不查。否则以
     * 深度 2、topK 为节点上限、2000 token 预算检索：事件内容作上下文正文，来源与
     * 发生时间作引用，关系边编码为「图类型:关系码」标签。
     *
     * @param query Agent 上下文查询：租户、命名空间、文本、topK，
     *              filters 须含 subjectType 与 subjectId
     * @return 记忆事件转换的上下文条目；命名空间不匹配或缺主体时为空列表
     */
    @Override
    public List<ContextItem> retrieve(ContextQuery query) {
        if (query.namespace() == null
                || query.namespace().isBlank()
                || (!"memory".equalsIgnoreCase(query.namespace())
                        && !"magma".equalsIgnoreCase(query.namespace()))) return List.of();
        String subjectType = query.filters().get("subjectType");
        String subjectId = query.filters().get("subjectId");
        if (subjectType == null
                || subjectType.isBlank()
                || subjectId == null
                || subjectId.isBlank()) return List.of();
        MemoryQuery magmaQuery =
                new MemoryQuery(
                        query.tenantId(),
                        query.namespace(),
                        subjectType,
                        subjectId,
                        query.text(),
                        null,
                        null,
                        null,
                        2,
                        query.topK(),
                        2000);
        return memory.retrieve(magmaQuery).stream()
                .map(
                        path ->
                                new ContextItem(
                                        "MEMORY_EVENT",
                                        path.event().id(),
                                        path.event().createdAt().toString(),
                                        path.event().content(),
                                        path.score(),
                                        new ContextCitation(
                                                path.event().eventType(),
                                                path.event().sourceId(),
                                                path.event().occurredAt().toString(),
                                                null),
                                        path.edges().stream()
                                                .map(
                                                        e ->
                                                                e.graphType().name()
                                                                        + ":"
                                                                        + e.relationType().code())
                                                .toList(),
                                        "tenant-subject",
                                        0,
                                        path.event().occurredAt()))
                .toList();
    }
}
