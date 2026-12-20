package com.shiyu.ai.agent.contract.runtime;

/**
 * 上下文条目可见性策略：组装时逐条判定候选条目能否进入结果。
 * 默认实现 fail-closed 校验 accessScope：来源标签（subject、knowledge-access、
 * tenant-subject）须与查询命名空间相符，参数化 scope（tenant 必填，
 * 可选 user、namespace）须与查询的租户、所有者、命名空间一致，
 * 无法识别的 scope 一律拒绝；标签所代表的租户与所有者范围由各检索来源在查询时保证。
 */
public interface ContextPolicy {
    /**
     * 判定条目对本次查询是否可见。
     *
     * @param item 候选上下文条目
     * @param query 本次组装查询，含租户、所有者与命名空间
     * @return 可进入组装结果时为 true
     */
    boolean canRead(ContextItem item, ContextQuery query);
}
