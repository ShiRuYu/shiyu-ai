package com.shiyu.ai.memory.implementation.domain.magma.model;

import com.shiyu.ai.memory.contract.model.*;

import java.util.List;

/**
 * 记忆检索结果：按分数排序的路径列表加追踪标识，traceId 可回查
 * {@link MemoryRetrievalTrace} 复盘本次检索的锚点与过滤过程。
 *
 * @param paths 结果路径列表，为空时归一化为空列表
 * @param traceId 本次检索的追踪标识
 */
public record MemoryRetrievalResult(List<MemoryPath> paths, String traceId) {
    public MemoryRetrievalResult {
        paths = paths == null ? List.of() : List.copyOf(paths);
    }
}
