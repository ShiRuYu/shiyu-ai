package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.education.implementation.domain.AbilityValue;
import com.shiyu.ai.education.implementation.domain.BloomTaxonomy;
import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 学生知识点能力值服务：按布鲁姆六维（记忆/理解/应用/分析/评价/创造）记录掌握度。
 * 综合掌握度为六维加权和（权重 0.15/0.20/0.25/0.20/0.10/0.10），分数上限 100；
 * 所有读写均限定在调用方租户内。
 */
public interface AbilityService {

    /**
     * 读取某学生在某知识点上的六维能力值；尚无记录时返回各维为 0 的空值，不落库。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param knowledgeId 知识点标识
     * @return 六维分数与最近更新时间；无记录时各维为 0
     */
    AbilityValue get(ActorContext actor, Long studentId, Long knowledgeId);

    /**
     * 按本次作答正确率增量抬升指定维度的分数：新分 = 现分 + (100 - 现分) × 正确率 × 0.1，封顶 100。
     * 无既有记录时先以六维 0 建行再更新；同时按权重重算综合掌握度并刷新更新时间。
     *
     * @param actor 调用方上下文，其租户决定数据隔离范围
     * @param studentId 学生标识
     * @param knowledgeId 知识点标识
     * @param dimension 本次作答对应的布鲁姆维度，只调整该维
     * @param accuracy 本次正确率（0~1），为 0 时分数不变
     */
    void update(
            ActorContext actor,
            Long studentId,
            Long knowledgeId,
            BloomTaxonomy dimension,
            double accuracy);
}
