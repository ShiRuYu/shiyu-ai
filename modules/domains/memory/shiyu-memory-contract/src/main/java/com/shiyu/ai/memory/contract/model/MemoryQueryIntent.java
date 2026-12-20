package com.shiyu.ai.memory.contract.model;

/**
 * 查询意图，决定检索时各关系图的权重：与意图同名的图加权（1.35），其余图
 * 降权（0.85），HYBRID 时四图等权（1.0）。SEMANTIC 看语义相似、TEMPORAL 看
 * 时间先后、CAUSAL 看因果、ENTITY 看同主体/实体关联。
 */
public enum MemoryQueryIntent {
    SEMANTIC,
    TEMPORAL,
    CAUSAL,
    ENTITY,
    HYBRID;

    /**
     * 按关键词从查询文本推断意图，优先级为因果 &gt; 时间 &gt; 实体，中英文关键词
     * 均匹配；无命中（含 null、空文本）返回 SEMANTIC，永不返回 HYBRID，
     * HYBRID 只能由调用方显式指定。
     *
     * @param text 查询文本，可为 null
     * @return 推断出的查询意图
     */
    public static MemoryQueryIntent infer(String text) {
        String value = text == null ? "" : text.toLowerCase(java.util.Locale.ROOT);
        if (value.matches(".*(why|because|cause|result|impact|导致|原因|影响|结果).*")) return CAUSAL;
        if (value.matches(".*(when|before|after|during|since|时间|之前|之后|何时|变化).*")) return TEMPORAL;
        if (value.matches(".*(who|which|about|related|关于|哪个|谁|对象).*")) return ENTITY;
        return SEMANTIC;
    }
}
