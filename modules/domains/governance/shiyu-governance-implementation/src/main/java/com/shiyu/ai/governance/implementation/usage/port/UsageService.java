package com.shiyu.ai.governance.implementation.usage.port;

import java.util.List;
import java.util.Map;

/**
 * 当前租户的用量统计查询门面（只读）。
 *
 * <p>所有查询只统计当前 TenantScope 租户的数据，窗口在仓储层钳制
 * （天 ≤366、周 ≤52、月 ≤12）；跨租户的全平台统计走 PlatformUsageService，
 * 两者不得混用。
 */
public interface UsageService {
    /**
     * 查询当前租户用量概览，只统计最近 {@code days} 天。
     *
     * @param days 向前统计的天数。
     * @return 当前租户的用量概览。
     */
    Map<String, Object> overview(int days);

    /**
     * 查询当前租户用量概览，默认最近 30 天。
     *
     * @return 当前租户的用量概览。
     */
    default Map<String, Object> overview() {
        return overview(30);
    }

    /**
     * 查询当前租户按日用量。
     *
     * @param days 查询的天数。
     * @return 按日聚合的用量。
     */
    List<Map<String, Object>> byDay(int days);

    /**
     * 查询当前租户按周用量。
     *
     * @param weeks 查询的周数。
     * @return 按周聚合的用量。
     */
    List<Map<String, Object>> byWeek(int weeks);

    /**
     * 查询当前租户按月用量。
     *
     * @param months 查询的月数。
     * @return 按月聚合的用量。
     */
    List<Map<String, Object>> byMonth(int months);

    /**
     * 查询当前租户按模型用量，只统计最近 {@code days} 天。
     *
     * @param days 向前统计的天数。
     * @return 按模型聚合的用量。
     */
    List<Map<String, Object>> byModel(int days);

    /**
     * 查询当前租户按模型用量，默认最近 30 天。
     *
     * @return 按模型聚合的用量。
     */
    default List<Map<String, Object>> byModel() {
        return byModel(30);
    }

    /**
     * 查询当前租户按日 LLM 用量。
     *
     * @param days 查询的天数。
     * @return 按日聚合的 LLM 用量。
     */
    List<Map<String, Object>> llmByDay(int days);

    /**
     * 查询当前租户按周 LLM 用量。
     *
     * @param weeks 查询的周数。
     * @return 按周聚合的 LLM 用量。
     */
    List<Map<String, Object>> llmByWeek(int weeks);

    /**
     * 查询当前租户按月 LLM 用量。
     *
     * @param months 查询的月数。
     * @return 按月聚合的 LLM 用量。
     */
    List<Map<String, Object>> llmByMonth(int months);

    /**
     * 查询当前租户 Embedding 用量概览，只统计最近 {@code days} 天。
     *
     * @param days 向前统计的天数。
     * @return Embedding 用量概览。
     */
    Map<String, Object> embeddingOverview(int days);

    /**
     * 查询当前租户 Embedding 用量概览，默认最近 30 天。
     *
     * @return Embedding 用量概览。
     */
    default Map<String, Object> embeddingOverview() {
        return embeddingOverview(30);
    }
}
