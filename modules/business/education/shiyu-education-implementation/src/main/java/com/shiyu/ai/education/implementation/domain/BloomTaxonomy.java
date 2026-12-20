package com.shiyu.ai.education.implementation.domain;

import lombok.Getter;

/**
 * 定义 Bloom Taxonomy 可用的枚举值及其业务语义。
 */
@Getter
public enum BloomTaxonomy {
    REMEMBER("记忆", 1, 0.15),
    UNDERSTAND("理解", 2, 0.20),
    APPLY("应用", 3, 0.25),
    ANALYZE("分析", 4, 0.20),
    EVALUATE("评价", 5, 0.10),
    CREATE("创造", 6, 0.10);

    /**
     * 认知层级的中文名称（记忆/理解/应用/分析/评价/创造），展示用。
     */
    private final String label;
    /**
     * 认知层级序号，1（记忆）到 6（创造），数值越大层级越高。
     */
    private final int level;
    /**
     * 该维度在综合掌握度（overallMastery）加权汇总中的权重，六维权重之和为 1。
     */
    private final double weight;

    BloomTaxonomy(String label, int level, double weight) {
        this.label = label;
        this.level = level;
        this.weight = weight;
    }
}
