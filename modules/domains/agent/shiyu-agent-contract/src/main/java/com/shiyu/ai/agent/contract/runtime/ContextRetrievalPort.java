package com.shiyu.ai.agent.contract.runtime;

import java.util.List;

/**
 * 单一来源的上下文检索端口：知识库、记忆等来源各实现一份，
 * 由 {@link ContextAssemblyPort} 汇聚。查询命名空间与本来源不匹配时
 * 返回空列表而非报错，以便多来源并行组装。
 */
public interface ContextRetrievalPort {
    /**
     * 在本来源内按查询文本检索候选条目，范围限定在查询的租户与所有者内。
     *
     * @param query 租户、所有者、命名空间、查询文本、topK 与过滤条件
     * @return 候选条目（含分数、引用与 accessScope），无命中或命名空间不匹配时为空列表
     */
    List<ContextItem> retrieve(ContextQuery query);
}
