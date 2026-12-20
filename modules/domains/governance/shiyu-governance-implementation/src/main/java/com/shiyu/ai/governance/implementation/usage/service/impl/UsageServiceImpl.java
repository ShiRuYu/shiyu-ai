package com.shiyu.ai.governance.implementation.usage.service.impl;

import com.shiyu.ai.governance.implementation.usage.port.repository.UsageRecordRepository;
import com.shiyu.ai.governance.implementation.usage.port.UsageService;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 当前租户用量统计服务：把 {@link UsageService} 查询转发到租户侧仓储。
 *
 * <p>租户隔离、窗口钳制与 token/费用聚合口径都在仓储层实现，本类不做额外
 * 加工；跨租户统计走 PlatformUsageService。
 */
@Service
@RequiredArgsConstructor
public class UsageServiceImpl implements UsageService {
    /** 当前租户的用量记录仓储。 */
    private final UsageRecordRepository repository;

    /**
     * 当前租户用量概览：总调用数/平均延迟覆盖全部类型，token 与费用只汇总 LLM；
     * 有未知费用时 total_cost 为 null。
     *
     * @param days 向前统计的天数，上限 366
     * @return 用量概览（total_calls、total_tokens、total_cost 等）
     */
    public Map<String, Object> overview(int days) {
        return repository.getOverview(days);
    }

    /**
     * 当前租户按日用量：全部类型分行的调用次数与平均延迟，日期倒序。
     *
     * @param days 向前统计的天数，{@code <=0} 时返回空集合
     * @return 按日聚合行（usage_date、usage_type、call_count、avg_latency_ms）
     */
    public List<Map<String, Object>> byDay(int days) {
        return repository.aggregateByDay(days);
    }

    /**
     * 当前租户按 ISO 周用量：全部类型分行的调用次数与平均延迟，周倒序。
     *
     * @param weeks 向前统计的周数，{@code <=0} 时返回空集合
     * @return 按周聚合行（usage_week、usage_type、call_count、avg_latency_ms）
     */
    public List<Map<String, Object>> byWeek(int weeks) {
        return repository.aggregateByWeek(weeks);
    }

    /**
     * 当前租户按月用量：全部类型分行的调用次数与平均延迟，月倒序。
     *
     * @param months 向前统计的月数，{@code <=0} 时返回空集合
     * @return 按月聚合行（usage_month、usage_type、call_count、avg_latency_ms）
     */
    public List<Map<String, Object>> byMonth(int months) {
        return repository.aggregateByMonth(months);
    }

    /**
     * 当前租户按平台 + 模型聚合的 LLM 用量，按总 token 降序；
     * 组内有未知费用时该行 total_cost 为 null。
     *
     * @param days 向前统计的天数，上限 366
     * @return 按模型聚合行（platform、model、call_count、total_tokens、total_cost 等）
     */
    public List<Map<String, Object>> byModel(int days) {
        return repository.aggregateByModel(days);
    }

    /**
     * 当前租户按日 LLM 用量（调用数、token、费用、平均延迟），日期倒序。
     *
     * @param days 向前统计的天数，钳制为 0~366
     * @return 按日 LLM 聚合行（usage_date 及 LLM 指标）
     */
    public List<Map<String, Object>> llmByDay(int days) {
        return repository.aggregateLlmByDay(days);
    }

    /**
     * 当前租户按 ISO 周 LLM 用量（调用数、token、费用、平均延迟），周倒序。
     *
     * @param weeks 向前统计的周数，钳制为 0~52
     * @return 按周 LLM 聚合行（usage_week 及 LLM 指标）
     */
    public List<Map<String, Object>> llmByWeek(int weeks) {
        return repository.aggregateLlmByWeek(weeks);
    }

    /**
     * 当前租户按月 LLM 用量（调用数、token、费用、平均延迟），月倒序。
     *
     * @param months 向前统计的月数，钳制为 0~12
     * @return 按月 LLM 聚合行（usage_month 及 LLM 指标）
     */
    public List<Map<String, Object>> llmByMonth(int months) {
        return repository.aggregateLlmByMonth(months);
    }

    /**
     * 当前租户 Embedding 用量概览：调用数、估算 token、向量总数与平均延迟。
     *
     * @param days 向前统计的天数，上限 366
     * @return Embedding 概览（total_calls、total_estimated_tokens、total_vectors 等）
     */
    public Map<String, Object> embeddingOverview(int days) {
        return repository.getEmbeddingOverview(days);
    }
}
