package com.shiyu.ai.governance.implementation.usage.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.governance.implementation.usage.persistence.dataobject.UsageRecordDO;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 用量记录的 MyBatis 映射器，固定走 agent 数据源。
 *
 * <p>普通方法都带 tenant_id 条件做租户隔离；带 AllTenants 后缀及
 * selectAll* 方法不带租户条件，只供全平台跨租户统计使用，不得用于租户侧查询。
 * 聚合窗口以 create_time 为准，token/费用明细不在 SQL 中汇总，
 * 由仓储层解析 extInfo 后在内存中聚合。
 */
@Mapper
@UseDataSource("agent")
public interface UsageRecordMapper extends BaseMapperFlex<UsageRecordDO> {

    /**
     * 明细查询的列清单（驼峰别名对齐 DO 字段）；不含 source/correlation/cost/
     * occurredAt，聚合所需的 token 与费用从 extInfo 解析。
     */
    String RECORD_COLUMNS =
            "id, usage_type AS usageType, latency_ms AS latencyMs, "
                    + "user_id AS userId, session_id AS sessionId, ext_info AS extInfo, "
                    + "input_tokens AS inputTokens, output_tokens AS outputTokens, "
                    + "tenant_id AS tenantId, "
                    + "create_time AS createTime";

    /**
     * 按日统计当前租户的调用次数和平均延迟。
     *
     * @param days 向前统计的天数。
     * @param tenantId 当前租户标识。
     * @return 按日期和用量类型聚合的统计结果。
     */
    @Select(
            "SELECT CAST(create_time AS DATE) as usage_date, "
                    + "usage_type, "
                    + "COUNT(*) as call_count, "
                    + "AVG(latency_ms) as avg_latency_ms "
                    + "FROM governance_usage_record "
                    + "WHERE create_time >= DATEADD('DAY', -#{days}, CURRENT_TIMESTAMP) "
                    + "AND tenant_id = #{tenantId} "
                    + "GROUP BY CAST(create_time AS DATE), usage_type "
                    + "ORDER BY usage_date DESC")
    List<Map<String, Object>> aggregateByDay(
            @Param("days") int days, @Param("tenantId") long tenantId);




    /**
     * 按周统计租户用量记录的调用次数和平均延迟。
     *
     * @param weeks 向前统计的周数。
     * @param tenantId 当前租户标识。
     * @return 按周和用量类型聚合的统计结果。
     */
    @Select(
            "SELECT CAST(ISO_YEAR(create_time) AS VARCHAR) || '-' || "
                    + "LPAD(CAST(ISO_WEEK(create_time) AS VARCHAR), 2, '0') as usage_week, "
                    + "usage_type, "
                    + "COUNT(*) as call_count, "
                    + "AVG(latency_ms) as avg_latency_ms "
                    + "FROM governance_usage_record "
                    + "WHERE create_time >= DATEADD('WEEK', -#{weeks}, CURRENT_TIMESTAMP) "
                    + "AND tenant_id = #{tenantId} "
                    + "GROUP BY CAST(ISO_YEAR(create_time) AS VARCHAR) || '-' || "
                    + "LPAD(CAST(ISO_WEEK(create_time) AS VARCHAR), 2, '0'), usage_type "
                    + "ORDER BY usage_week DESC")
    List<Map<String, Object>> aggregateByWeek(
            @Param("weeks") int weeks, @Param("tenantId") long tenantId);



    /**
     * 按月统计租户用量记录的调用次数和平均延迟。
     *
     * @param months 向前统计的月数。
     * @param tenantId 当前租户标识。
     * @return 按月和用量类型聚合的统计结果。
     */
    @Select(
            "SELECT FORMATDATETIME(create_time, 'yyyy-MM') as usage_month, "
                    + "usage_type, "
                    + "COUNT(*) as call_count, "
                    + "AVG(latency_ms) as avg_latency_ms "
                    + "FROM governance_usage_record "
                    + "WHERE create_time >= DATEADD('MONTH', -#{months}, CURRENT_TIMESTAMP) "
                    + "AND tenant_id = #{tenantId} "
                    + "GROUP BY FORMATDATETIME(create_time, 'yyyy-MM'), usage_type "
                    + "ORDER BY usage_month DESC")
    List<Map<String, Object>> aggregateByMonth(
            @Param("months") int months, @Param("tenantId") long tenantId);


    /**
     * 汇总当前租户指定时间范围内的调用次数、平均延迟和用量类型数量。
     *
     * @param tenantId 当前租户标识。
     * @param start 起始时间，不包含早于该时间的记录。
     * @return 当前租户的概览统计结果。
     */
    @Select(
            "SELECT COUNT(*) as total_calls, "
                    + "AVG(latency_ms) as avg_latency_ms, "
                    + "COUNT(DISTINCT usage_type) as type_count "
                    + "FROM governance_usage_record WHERE 1 = 1 "
                    + "AND tenant_id = #{tenantId} "
                    + "AND create_time >= #{start}")
    Map<String, Object> getOverviewSince(
            @Param("tenantId") long tenantId, @Param("start") LocalDateTime start);

    /**
     * 查询指定时间之后当前租户的用量记录。
     *
     * @param start 起始时间，不包含早于该时间的记录。
     * @param tenantId 当前租户标识。
     * @return 当前租户的用量记录。
     */
    @Select(
            "SELECT "
                    + RECORD_COLUMNS
                    + " FROM governance_usage_record WHERE create_time >= #{start} "
                    + "AND tenant_id = #{tenantId}")
    List<UsageRecordDO> selectRecordsSince(
            @Param("start") LocalDateTime start, @Param("tenantId") long tenantId);


    /**
     * 查询指定时间之后当前租户的 LLM 用量记录。
     *
     * @param start 起始时间，不包含早于该时间的记录。
     * @param tenantId 当前租户标识。
     * @return 当前租户的 LLM 用量记录。
     */
    @Select(
            "SELECT "
                    + RECORD_COLUMNS
                    + " FROM governance_usage_record WHERE usage_type = 'LLM' AND create_time >="
                    + " #{start} "
                    + "AND tenant_id = #{tenantId}")
    List<UsageRecordDO> selectLlmRecordsSince(
            @Param("start") LocalDateTime start, @Param("tenantId") long tenantId);

    /**
     * 查询指定时间之后当前租户的 Embedding 用量记录。
     *
     * @param start 起始时间，不包含早于该时间的记录。
     * @param tenantId 当前租户标识。
     * @return 当前租户的 Embedding 用量记录。
     */
    @Select(
            "SELECT "
                    + RECORD_COLUMNS
                    + " FROM governance_usage_record WHERE usage_type = 'EMBEDDING' AND create_time >="
                    + " #{start} "
                    + "AND tenant_id = #{tenantId}")
    List<UsageRecordDO> selectEmbeddingRecordsSince(
            @Param("start") LocalDateTime start, @Param("tenantId") long tenantId);

    /**
     * 查询指定租户自 {@code start}（含）起的 LLM 用量记录，供当日配额 token 汇总。
     *
     * <p>不设结束时间上界，调用方传入当日零点即统计今日至今；结果不含
     * input/output token 列，token 数由调用方从 extInfo 的 totalTokens 读取，
     * 缺失该字段的记录按 0 计。
     *
     * @param tenantId 目标租户标识
     * @param start 起始时间（含），通常为当日零点
     * @return 该租户起始时间之后的 LLM 用量记录，无记录时为空集合
     */
    @Select(
            "SELECT r.id, r.usage_type AS usageType, r.latency_ms AS latencyMs, r.user_id AS"
                    + " userId, r.tenant_id AS tenantId, r.session_id AS sessionId, r.ext_info AS"
                    + " extInfo, r.create_time AS createTime FROM governance_usage_record r WHERE"
                    + " r.usage_type = 'LLM' AND r.tenant_id = #{tenantId} AND r.create_time >="
                    + " #{start}")
    List<UsageRecordDO> selectLlmTodayByTenantId(
            @Param("tenantId") Long tenantId, @Param("start") LocalDateTime start);

    /** 查询平台统计所需的时间范围内全部记录。 */
    @Select(
            "SELECT " + RECORD_COLUMNS
                    + " FROM governance_usage_record WHERE create_time >= #{start}")
    List<UsageRecordDO> selectAllRecordsSince(@Param("start") LocalDateTime start);

    /** 查询平台统计所需的时间范围内全部 LLM 记录。 */
    @Select(
            "SELECT " + RECORD_COLUMNS
                    + " FROM governance_usage_record WHERE usage_type = 'LLM'"
                    + " AND create_time >= #{start}")
    List<UsageRecordDO> selectAllLlmRecordsSince(@Param("start") LocalDateTime start);

    /** 查询平台统计所需的时间范围内全部 Embedding 记录。 */
    @Select(
            "SELECT " + RECORD_COLUMNS
                    + " FROM governance_usage_record WHERE usage_type = 'EMBEDDING'"
                    + " AND create_time >= #{start}")
    List<UsageRecordDO> selectAllEmbeddingRecordsSince(@Param("start") LocalDateTime start);

    /** 查询全部租户的按日统计。 */
    @Select(
            "SELECT CAST(create_time AS DATE) as usage_date, usage_type, "
                    + "COUNT(*) as call_count, AVG(latency_ms) as avg_latency_ms "
                    + "FROM governance_usage_record "
                    + "WHERE create_time >= DATEADD('DAY', -#{days}, CURRENT_TIMESTAMP) "
                    + "GROUP BY CAST(create_time AS DATE), usage_type ORDER BY usage_date DESC")
    List<Map<String, Object>> aggregateByDayAllTenants(@Param("days") int days);

    /** 查询全部租户的按周统计。 */
    @Select(
            "SELECT CAST(ISO_YEAR(create_time) AS VARCHAR) || '-' || "
                    + "LPAD(CAST(ISO_WEEK(create_time) AS VARCHAR), 2, '0') as usage_week, "
                    + "usage_type, "
                    + "COUNT(*) as call_count, AVG(latency_ms) as avg_latency_ms "
                    + "FROM governance_usage_record "
                    + "WHERE create_time >= DATEADD('WEEK', -#{weeks}, CURRENT_TIMESTAMP) "
                    + "GROUP BY CAST(ISO_YEAR(create_time) AS VARCHAR) || '-' || "
                    + "LPAD(CAST(ISO_WEEK(create_time) AS VARCHAR), 2, '0'), usage_type "
                    + "ORDER BY usage_week DESC")
    List<Map<String, Object>> aggregateByWeekAllTenants(@Param("weeks") int weeks);

    /** 查询全部租户的按月统计。 */
    @Select(
            "SELECT FORMATDATETIME(create_time, 'yyyy-MM') as usage_month, usage_type, "
                    + "COUNT(*) as call_count, AVG(latency_ms) as avg_latency_ms "
                    + "FROM governance_usage_record "
                    + "WHERE create_time >= DATEADD('MONTH', -#{months}, CURRENT_TIMESTAMP) "
                    + "GROUP BY FORMATDATETIME(create_time, 'yyyy-MM'), usage_type "
                    + "ORDER BY usage_month DESC")
    List<Map<String, Object>> aggregateByMonthAllTenants(@Param("months") int months);

    /** 查询全部租户指定时间范围内的概览。 */
    @Select(
            "SELECT COUNT(*) as total_calls, AVG(latency_ms) as avg_latency_ms, "
                    + "COUNT(DISTINCT usage_type) as type_count "
                    + "FROM governance_usage_record WHERE create_time >= #{start}")
    Map<String, Object> getOverviewSinceAllTenants(@Param("start") LocalDateTime start);
}
