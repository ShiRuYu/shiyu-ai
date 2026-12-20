package com.shiyu.ai.governance.implementation.usage.port.repository;

import com.shiyu.ai.governance.implementation.usage.domain.model.UsageRecordBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Map;

/**
 * 当前租户的用量记录仓储端口：幂等写入 + 按期/按模型聚合统计。
 *
 * <p>写入要求记录租户与当前 TenantScope 一致；聚合只统计当前租户，
 * 窗口钳制为天 ≤366、周 ≤52、月 ≤12。token/费用口径见实现类：
 * 费用未知的调用单独计数并使汇总 total_cost 为 null。
 */
public interface UsageRecordRepository {
    /**
     * 写入一条用量记录并回填主键；同租户下 sourceType + sourceId 重复时
     * 抛唯一键冲突，不做去重。
     *
     * @param record 待写入的用量记录，tenantId 必须与当前租户一致
     */
    void insert(UsageRecordBO record);

    /**
     * 幂等写入：同一租户下相同 sourceType + sourceId 的业务事件只落一条。
     *
     * <p>默认实现直接委托 {@link #insert} 并恒返回 true，不具备去重能力；
     * 生产实现靠唯一键冲突判定重复。
     *
     * @param record 待写入的用量记录
     * @return true 表示本次新插入；false 表示该业务事件已记录过
     */
    default boolean insertIfAbsent(UsageRecordBO record) {
        insert(record);
        return true;
    }

    /**
     * 按日聚合当前租户全部用量类型的调用次数与平均延迟（类型分行、日期倒序）。
     *
     * @param days 向前统计的天数，{@code <=0} 时返回空集合
     * @return 每行含 usage_date、usage_type、call_count、avg_latency_ms
     */
    List<Map<String, Object>> aggregateByDay(int days);

    /**
     * 按 ISO 周聚合当前租户全部用量类型的调用次数与平均延迟（类型分行、周倒序）。
     *
     * @param weeks 向前统计的周数，{@code <=0} 时返回空集合
     * @return 每行含 usage_week、usage_type、call_count、avg_latency_ms
     */
    List<Map<String, Object>> aggregateByWeek(int weeks);

    /**
     * 按月聚合当前租户全部用量类型的调用次数与平均延迟（类型分行、月倒序）。
     *
     * @param months 向前统计的月数，{@code <=0} 时返回空集合
     * @return 每行含 usage_month、usage_type、call_count、avg_latency_ms
     */
    List<Map<String, Object>> aggregateByMonth(int months);

    /**
     * 当前租户用量概览：总调用数/平均延迟覆盖全部类型，token 与费用只汇总 LLM。
     *
     * <p>窗口上限 366 天；存在费用未知的 LLM 调用时 total_cost 为 null，
     * 并以 unknown_cost_calls 计数。
     *
     * @param days 向前统计的天数，上限 366
     * @return 含 total_calls、total_tokens、total_cost、unknown_cost_calls、
     *         avg_latency_ms、platform_count、model_count 的概览
     */
    Map<String, Object> getOverview(int days);

    /**
     * 当前租户用量概览，默认最近 30 天，口径见 {@link #getOverview(int)}。
     *
     * @return 最近 30 天的用量概览
     */
    default Map<String, Object> getOverview() {
        return getOverview(30);
    }

    /**
     * 按平台 + 模型聚合当前租户 LLM 用量，按总 token 降序。
     *
     * <p>窗口上限 366 天；平台/模型取自 extInfo，缺失归入 UNKNOWN；
     * 组内有未知费用时该行 total_cost 为 null。
     *
     * @param days 向前统计的天数，上限 366
     * @return 每行含 platform、model 及 LLM 聚合指标
     */
    List<Map<String, Object>> aggregateByModel(int days);

    /**
     * 按平台 + 模型聚合当前租户 LLM 用量，默认最近 30 天，
     * 口径见 {@link #aggregateByModel(int)}。
     *
     * @return 最近 30 天按模型聚合的 LLM 用量
     */
    default List<Map<String, Object>> aggregateByModel() {
        return aggregateByModel(30);
    }

    /**
     * 按日聚合当前租户 LLM 用量的调用数、token、费用与平均延迟，日期倒序。
     *
     * @param days 向前统计的天数，钳制为 0~366
     * @return 每行含 usage_date 及 LLM 聚合指标
     */
    List<Map<String, Object>> aggregateLlmByDay(int days);

    /**
     * 按 ISO 周聚合当前租户 LLM 用量的调用数、token、费用与平均延迟，周倒序。
     *
     * @param weeks 向前统计的周数，钳制为 0~52
     * @return 每行含 usage_week 及 LLM 聚合指标
     */
    List<Map<String, Object>> aggregateLlmByWeek(int weeks);

    /**
     * 按月聚合当前租户 LLM 用量的调用数、token、费用与平均延迟，月倒序。
     *
     * @param months 向前统计的月数，钳制为 0~12
     * @return 每行含 usage_month 及 LLM 聚合指标
     */
    List<Map<String, Object>> aggregateLlmByMonth(int months);

    /**
     * 当前租户 Embedding 用量概览：调用数、估算 token、向量总数与平均延迟。
     *
     * <p>窗口上限 366 天；Embedding 不计费用。
     *
     * @param days 向前统计的天数，上限 366
     * @return 含 total_calls、total_estimated_tokens、total_vectors、avg_latency_ms 的概览
     */
    Map<String, Object> getEmbeddingOverview(int days);

    /**
     * 当前租户 Embedding 用量概览，默认最近 30 天，
     * 口径见 {@link #getEmbeddingOverview(int)}。
     *
     * @return 最近 30 天的 Embedding 用量概览
     */
    default Map<String, Object> getEmbeddingOverview() {
        return getEmbeddingOverview(30);
    }

    /**
     * 汇总指定租户今日（本地时区零点至今）LLM 总 token，供日配额判定；
     * 目标租户必须与当前 TenantScope 一致。
     *
     * @param tenantId 目标租户
     * @return 今日 LLM 总 token，无记录时为 0
     */
    Long sumLlmTodayTokensByTenantId(TenantId tenantId);
}
