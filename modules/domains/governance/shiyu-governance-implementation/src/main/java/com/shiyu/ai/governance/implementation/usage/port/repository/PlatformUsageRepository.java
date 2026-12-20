package com.shiyu.ai.governance.implementation.usage.port.repository;

/**
 * 全平台（跨租户）用量统计仓储端口，只读、无租户过滤。
 *
 * <p>与租户侧 {@link UsageRecordRepository} 的同名聚合口径一致，区别仅在统计
 * 范围为全部租户；只能供平台管理统计使用，不得暴露给租户侧查询。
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
