package com.shiyu.ai.memory.contract.model;

import java.util.List;

/**
 * 记忆检索的一条结果路径：命中的事件、综合分数与到达它的边链，
 * 边链即解释依据（为什么这条记忆与查询相关）。
 *
 * @param event 命中的记忆事件
 * @param score 路径综合分数，排序以此为准
 * @param edges 从锚点到该事件的边链，为空时归一化为空列表（直接命中）
 */
public record MemoryPath(MemoryEvent event, double score, List<MemoryEdge> edges) {
    public MemoryPath {
        edges = edges == null ? List.of() : List.copyOf(edges);
    }
}
