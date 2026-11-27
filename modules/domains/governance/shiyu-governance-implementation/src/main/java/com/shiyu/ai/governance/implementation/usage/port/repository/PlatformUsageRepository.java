package com.shiyu.ai.governance.implementation.usage.port.repository;

/**
 * 负责 平台 用量 的持久化查询、保存和删除，并维护数据访问边界。
 */
public interface PlatformUsageRepository {
    /** 查询全平台用量概览，只统计最近 {@code days} 天。 */
    java.util.Map<String, Object> getOverview(int days);
    /** 查询全平台用量概览，默认最近 30 天。 */
    default java.util.Map<String, Object> getOverview() {
        return getOverview(30);
    }
    /** 按最近指定天数汇总全平台用量。 */
    java.util.List<java.util.Map<String, Object>> aggregateByDay(int days);
    /** 按最近指定周数汇总全平台用量。 */
    java.util.List<java.util.Map<String, Object>> aggregateByWeek(int weeks);
    /** 按最近指定月数汇总全平台用量。 */
    java.util.List<java.util.Map<String, Object>> aggregateByMonth(int months);
    /** 按模型汇总全平台用量，只统计最近 {@code days} 天。 */
    java.util.List<java.util.Map<String, Object>> aggregateByModel(int days);
    /** 按模型汇总全平台用量，默认最近 30 天。 */
    default java.util.List<java.util.Map<String, Object>> aggregateByModel() {
        return aggregateByModel(30);
    }
    /** 按最近指定天数汇总全平台 LLM 用量。 */
    java.util.List<java.util.Map<String, Object>> aggregateLlmByDay(int days);
    /** 按最近指定周数汇总全平台 LLM 用量。 */
    java.util.List<java.util.Map<String, Object>> aggregateLlmByWeek(int weeks);
    /** 按最近指定月数汇总全平台 LLM 用量。 */
    java.util.List<java.util.Map<String, Object>> aggregateLlmByMonth(int months);
    /** 查询全平台 Embedding 用量概览，只统计最近 {@code days} 天。 */
    java.util.Map<String, Object> getEmbeddingOverview(int days);
    /** 查询全平台 Embedding 用量概览，默认最近 30 天。 */
    default java.util.Map<String, Object> getEmbeddingOverview() {
        return getEmbeddingOverview(30);
    }
}
