package com.shiyu.ai.memory.contract.api;

import com.shiyu.ai.memory.contract.model.MemoryPath;
import com.shiyu.ai.memory.contract.model.MemoryQuery;

import java.util.List;

/**
 * 记忆检索端口：按查询文本在指定租户、命名空间与主体范围内召回记忆，
 * 并沿关系图扩展成路径。仅返回请求方可读且已生效（ACTIVE）的事件。
 */
public interface MemoryQueryPort {
    /**
     * 语义召回与关键词命中混合取锚点事件，再按 maxDepth 沿所选图类型扩展，
     * 在 maxNodes、maxTokens 预算内按分数降序返回；每次检索落一条追踪记录。
     *
     * @param query 租户、命名空间、主体、查询文本、图类型、时间窗与深度/节点/token 预算；
     *              意图为空时由查询文本推断
     * @return 按分数降序的记忆路径（事件及到达该事件的关系边，锚点事件边为空）；
     *         无命中时为空列表
     */
    List<MemoryPath> retrieve(MemoryQuery query);
}
