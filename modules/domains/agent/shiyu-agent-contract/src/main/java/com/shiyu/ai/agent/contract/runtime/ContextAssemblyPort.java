package com.shiyu.ai.agent.contract.runtime;

/**
 * 上下文组装端口：汇聚多个 {@link ContextRetrievalPort} 来源（知识库、记忆等）
 * 的候选条目，经 {@link ContextPolicy} 过滤后按相关性分数降序截取 topK，
 * 并产出本次组装的追踪记录。
 */
public interface ContextAssemblyPort {
    /**
     * 按查询组装上下文条目。
     *
     * @param query 租户、所有者、命名空间、查询文本、topK 与过滤条件
     * @return 过滤并排序后的条目及追踪记录；无命中时条目为空列表
     */
    ContextResult retrieve(ContextQuery query);

    /**
     * 一次组装的结果。
     *
     * @param items 保留的上下文条目，为 null 时按空列表保存且不可变
     * @param trace 本次组装追踪，记录查询文本、命名空间与保留条目的来源标识
     */
    record ContextResult(java.util.List<ContextItem> items, ContextTrace trace) {
        public ContextResult {
            items = items == null ? java.util.List.of() : java.util.List.copyOf(items);
        }
    }
}
