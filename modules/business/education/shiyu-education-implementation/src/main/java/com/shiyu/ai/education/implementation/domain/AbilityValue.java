package com.shiyu.ai.education.implementation.domain;

import java.time.LocalDateTime;
import java.io.Serializable;

/**
 * 学生在单个知识点上的六维能力值，按布鲁姆认知层级拆分，由能力服务根据
 * 作答表现增量更新并持久化，推荐与薄弱点分析以此为据。
 *
 * @param studentId 学生标识
 * @param knowledgeId 知识点标识
 * @param remember 记忆维度掌握度，0-100
 * @param understand 理解维度掌握度，0-100
 * @param apply 应用维度掌握度，0-100
 * @param analyze 分析维度掌握度，0-100
 * @param evaluate 评价维度掌握度，0-100
 * @param create 创造维度掌握度，0-100
 * @param lastUpdated 最近一次更新时间
 */
public record AbilityValue(
        Long studentId,
        Long knowledgeId,
        double remember,
        double understand,
        double apply,
        double analyze,
        double evaluate,
        double create,
        LocalDateTime lastUpdated) implements Serializable {

    public double overallScore() {
        return remember * BloomTaxonomy.REMEMBER.getWeight()
                + understand * BloomTaxonomy.UNDERSTAND.getWeight()
                + apply * BloomTaxonomy.APPLY.getWeight()
                + analyze * BloomTaxonomy.ANALYZE.getWeight()
                + evaluate * BloomTaxonomy.EVALUATE.getWeight()
                + create * BloomTaxonomy.CREATE.getWeight();
    }

    public static AbilityValue empty(Long studentId, Long knowledgeId) {
        return new AbilityValue(studentId, knowledgeId, 0, 0, 0, 0, 0, 0, LocalDateTime.now());
    }
}
