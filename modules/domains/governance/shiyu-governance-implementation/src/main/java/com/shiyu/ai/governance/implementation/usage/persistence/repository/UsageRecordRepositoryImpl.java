package com.shiyu.ai.governance.implementation.usage.persistence.repository;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.governance.implementation.usage.domain.model.UsageRecordBO;
import com.shiyu.ai.governance.implementation.usage.persistence.dataobject.UsageRecordDO;
import com.shiyu.ai.governance.implementation.usage.persistence.mapper.UsageRecordMapper;
import com.shiyu.ai.governance.implementation.usage.port.repository.UsageRecordRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.model.contract.api.ModelCatalogPort;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

import javax.sql.DataSource;

/**
 * 用量记录仓储实现：写入幂等去重，并按日/周/月/模型聚合用量统计。
 *
 * <p>默认单租户模式：写入要求记录租户与当前 TenantScope 一致，查询强制带当前
 * 租户条件；平台统计以 allTenants=true 构造时才跨租户且不要求 TenantScope。
 * token 与费用不在 SQL 中汇总，而是取出窗口内记录后解析 extInfo 在内存聚合，
 * 窗口统一钳制（天 ≤366、周 ≤52、月 ≤12）避免无界扫描；PostgreSQL/MySQL 下
 * 按日/周/月调用与延迟聚合也在内存完成以避开方言日期函数，H2 走 mapper 的
 * SQL 聚合。费用未知（costKnown=false）的调用单独计数，且只要存在未知费用，
 * 汇总 total_cost 就返回 null 而非低估的金额。
 */
@Slf4j
@Component
@Primary
public class UsageRecordRepositoryImpl implements UsageRecordRepository {

    /** ISO 周字段，用于生成 yyyy-ww 形式的周聚合键。 */
    private static final WeekFields ISO_WEEK = WeekFields.ISO;

    /** 用量记录映射器，负责落库与明细/聚合查询。 */
    private final UsageRecordMapper usageRecordMapper;
    /** 模型目录，概览中统计已启用平台数与模型数。 */
    private final ModelCatalogPort modelCatalog;
    /** 数据源方言，决定按期聚合走内存还是 SQL。 */
    private final JdbcDialect dialect;
    private final boolean allTenants;

    /**
     * 以 H2 方言、单租户模式构造，主要供测试与本地装配使用。
     *
     * @param usageRecordMapper 用量记录映射器
     * @param modelCatalog 模型目录，用于概览的平台/模型计数
     */
    public UsageRecordRepositoryImpl(
            UsageRecordMapper usageRecordMapper, ModelCatalogPort modelCatalog) {
        this(usageRecordMapper, modelCatalog, JdbcDialect.fromProduct("H2"), false);
    }

    /**
     * Spring 装配构造：从 agent 数据源探测数据库方言，单租户模式运行。
     *
     * @param usageRecordMapper 用量记录映射器
     * @param modelCatalog 模型目录，用于概览的平台/模型计数
     * @param dataSource agent 数据源，仅用于探测方言
     */
    @Autowired
    public UsageRecordRepositoryImpl(
            UsageRecordMapper usageRecordMapper,
            ModelCatalogPort modelCatalog,
            @Qualifier("agentDataSource") DataSource dataSource) {
        this(usageRecordMapper, modelCatalog, JdbcDialect.detect(new JdbcTemplate(dataSource)), false);
    }

    protected UsageRecordRepositoryImpl(
            UsageRecordMapper usageRecordMapper,
            ModelCatalogPort modelCatalog,
            JdbcDialect dialect,
            boolean allTenants) {
        this.usageRecordMapper = usageRecordMapper;
        this.modelCatalog = modelCatalog;
        this.dialect = dialect;
        this.allTenants = allTenants;
    }

    /**
     * 写入一条用量记录，并把落库生成的主键回填到 {@code record}。
     *
     * <p>先校验 tenantId/userId 为正、sourceType/sourceId 非空，再要求记录租户与
     * 当前 TenantScope 一致，防止跨租户串写；(tenant_id, source_type, source_id)
     * 唯一冲突时抛出 DuplicateKeyException，不做去重吞没。
     *
     * @param record 待写入的用量记录，tenantId 必须与当前租户一致
     */
    @Override
    public void insert(UsageRecordBO record) {
        validateTenantScopedRecord(record);
        TenantScope.requireMatches(new TenantId(record.getTenantId()));
        UsageRecordDO data = MapstructUtils.convert(record, UsageRecordDO.class);
        usageRecordMapper.insertSelective(data);
        record.setId(data.getId());
    }

    /**
     * 幂等写入：同一租户下相同 sourceType + sourceId 的业务事件只落一条。
     *
     * <p>靠唯一键冲突判定重复并吞掉 DuplicateKeyException；校验失败、租户不匹配
     * 等其他异常照常抛出，不会被误判为重复。
     *
     * @param record 待写入的用量记录
     * @return true 表示本次新插入；false 表示该业务事件已记录过、本次跳过
     */
    @Override
    public boolean insertIfAbsent(UsageRecordBO record) {
        try {
            insert(record);
            return true;
        } catch (DuplicateKeyException duplicate) {
            log.debug(
                    "Duplicate usage record skipped: tenantId={}, userId={}, usageType={},"
                            + " sourceType={}, sourceId={}, correlationId={}, constraint={}",
                    record.getTenantId(),
                    record.getUserId(),
                    record.getUsageType(),
                    record.getSourceType(),
                    record.getSourceId(),
                    record.getCorrelationId(),
                    duplicate.getMessage());
            return false;
        }
    }

    /**
     * 按日聚合全部用量类型（LLM/EMBEDDING 分行）的调用次数与平均延迟。
     *
     * <p>单租户模式只统计当前租户；PostgreSQL/MySQL 在内存聚合且窗口钳制为
     * 366 天，H2 走 SQL 聚合。结果按日期倒序。
     *
     * @param days 向前统计的天数，{@code <=0} 时直接返回空集合
     * @return 每行含 usage_date、usage_type、call_count、avg_latency_ms
     */
    @Override
    public List<Map<String, Object>> aggregateByDay(int days) {
        if (!allTenants) TenantScope.require();
        if (days <= 0) return List.of();
        if (usesPortableAggregation()) {
            List<UsageRecordDO> portable = selectRecordsSince(daysBefore(days));
            if (portable != null) {
                return aggregateRecords(portable, "usage_date", time -> time.toLocalDate().toString());
            }
        }
        return safeRows(
                allTenants
                        ? usageRecordMapper.aggregateByDayAllTenants(days)
                        : usageRecordMapper.aggregateByDay(days, currentTenantValue()));
    }

    /**
     * 按 ISO 周（yyyy-ww）聚合全部用量类型的调用次数与平均延迟，用量类型分行。
     *
     * <p>单租户模式只统计当前租户；内存聚合路径窗口钳制为 52 周。结果按周倒序。
     *
     * @param weeks 向前统计的周数，{@code <=0} 时直接返回空集合
     * @return 每行含 usage_week、usage_type、call_count、avg_latency_ms
     */
    @Override
    public List<Map<String, Object>> aggregateByWeek(int weeks) {
        if (!allTenants) TenantScope.require();
        if (weeks <= 0) return List.of();
        if (usesPortableAggregation()) {
            List<UsageRecordDO> portable = selectRecordsSince(weeksBefore(weeks));
            if (portable != null) {
                return aggregateRecords(portable, "usage_week", this::weekKey);
            }
        }
        return safeRows(
                allTenants
                        ? usageRecordMapper.aggregateByWeekAllTenants(weeks)
                        : usageRecordMapper.aggregateByWeek(weeks, currentTenantValue()));
    }

    /**
     * 按月（yyyy-MM）聚合全部用量类型的调用次数与平均延迟，用量类型分行。
     *
     * <p>单租户模式只统计当前租户；内存聚合路径窗口钳制为 12 个月。结果按月倒序。
     *
     * @param months 向前统计的月数，{@code <=0} 时直接返回空集合
     * @return 每行含 usage_month、usage_type、call_count、avg_latency_ms
     */
    @Override
    public List<Map<String, Object>> aggregateByMonth(int months) {
        if (!allTenants) TenantScope.require();
        if (months <= 0) return List.of();
        if (usesPortableAggregation()) {
            List<UsageRecordDO> portable = selectRecordsSince(monthsBefore(months));
            if (portable != null) {
                return aggregateRecords(
                        portable, "usage_month", time -> YearMonth.from(time).toString());
            }
        }
        return safeRows(
                allTenants
                        ? usageRecordMapper.aggregateByMonthAllTenants(months)
                        : usageRecordMapper.aggregateByMonth(months, currentTenantValue()));
    }

    /**
     * 用量概览：总调用数与平均延迟覆盖全部用量类型，token 与费用只汇总 LLM 记录。
     *
     * <p>窗口钳制为 366 天（{@code days<=0} 时窗口为空）；token 取 extInfo 的
     * totalTokens，缺失时用结构化 input+output 兜底。只要有费用未知的 LLM 调用，
     * total_cost 返回 null 并以 unknown_cost_calls 计数，避免把未知费用按 0 低估。
     * platform_count/model_count 是模型目录中已启用的平台/模型数，与用量无关。
     *
     * @param days 向前统计的天数，上限 366
     * @return 含 total_calls、total_tokens、total_cost、unknown_cost_calls、
     *         avg_latency_ms、platform_count、model_count 的概览
     */
    @Override
    public Map<String, Object> getOverview(int days) {
        if (!allTenants) TenantScope.require();
        LocalDateTime start = daysBefore(days);
        Map<String, Object> databaseOverview =
                allTenants
                        ? usageRecordMapper.getOverviewSinceAllTenants(start)
                        : usageRecordMapper.getOverviewSince(currentTenantValue(), start);
        Map<String, Object> raw = databaseOverview == null ? Map.of() : databaseOverview;
        UsageMetrics llmMetrics = new UsageMetrics();
        for (UsageRecordDO record : safeRecords(selectLlmRecordsSince(start))) {
            llmMetrics.addLlm(record, parseExtInfo(record));
        }
        Map<String, Object> llmOverview = llmMetrics.toLlmRow();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put(
                "total_calls", longValue("total_calls", null, valueIgnoreCase(raw, "total_calls")));
        result.put("total_tokens", llmOverview.get("total_tokens"));
        result.put("total_cost", llmOverview.get("total_cost"));
        result.put("unknown_cost_calls", llmOverview.get("unknown_cost_calls"));
        result.put("avg_latency_ms", valueIgnoreCase(raw, "avg_latency_ms"));
        result.put("platform_count", modelCatalog.countEnabledPlatforms());
        result.put("model_count", modelCatalog.countEnabledModels());
        return result;
    }

    /**
     * 按平台 + 模型聚合 LLM 用量，平台/模型取自 extInfo，缺失时归入 UNKNOWN。
     *
     * <p>窗口钳制为 366 天；按总 token 降序排列，token 相同再按平台、模型升序。
     * 组内只要有费用未知的调用，该行 total_cost 为 null。
     *
     * @param days 向前统计的天数，上限 366
     * @return 每行含 platform、model、call_count、total_tokens、total_cost、
     *         unknown_cost_calls、avg_latency_ms
     */
    @Override
    public List<Map<String, Object>> aggregateByModel(int days) {
        if (!allTenants) TenantScope.require();
        Map<String, ModelMetrics> groups = new TreeMap<>();
        for (UsageRecordDO record : safeRecords(selectLlmRecordsSince(daysBefore(days)))) {
            Map<String, Object> extInfo = parseExtInfo(record);
            String platform = textValue(extInfo.get("platform"), "UNKNOWN");
            String model = textValue(extInfo.get("model"), "UNKNOWN");
            ModelMetrics metrics =
                    groups.computeIfAbsent(
                            platform + '\u0000' + model,
                            ignored -> new ModelMetrics(platform, model));
            metrics.addLlm(record, extInfo);
        }

        return groups.values().stream()
                .sorted(
                        Comparator.comparingLong(ModelMetrics::totalTokens)
                                .reversed()
                                .thenComparing(metrics -> metrics.platform)
                                .thenComparing(metrics -> metrics.model))
                .map(
                        metrics -> {
                            Map<String, Object> row = metrics.toLlmRow();
                            row.put("platform", metrics.platform);
                            row.put("model", metrics.model);
                            return row;
                        })
                .toList();
    }

    /**
     * 按日聚合 LLM 用量的调用数、token、费用与平均延迟，结果按日期倒序。
     *
     * @param days 向前统计的天数，钳制为 0~366；{@code <=0} 时窗口为空、返回空集合
     * @return 每行含 usage_date 及 LLM 聚合指标；有未知费用时该行 total_cost 为 null
     */
    @Override
    public List<Map<String, Object>> aggregateLlmByDay(int days) {
        if (!allTenants) TenantScope.require();
        return aggregateLlmByPeriod(
                daysBefore(days), "usage_date", time -> time.toLocalDate().toString());
    }

    /**
     * 按 ISO 周（yyyy-ww）聚合 LLM 用量的调用数、token、费用与平均延迟，按周倒序。
     *
     * @param weeks 向前统计的周数，钳制为 0~52；{@code <=0} 时返回空集合
     * @return 每行含 usage_week 及 LLM 聚合指标；有未知费用时该行 total_cost 为 null
     */
    @Override
    public List<Map<String, Object>> aggregateLlmByWeek(int weeks) {
        if (!allTenants) TenantScope.require();
        return aggregateLlmByPeriod(weeksBefore(weeks), "usage_week", this::weekKey);
    }

    /**
     * 按月（yyyy-MM）聚合 LLM 用量的调用数、token、费用与平均延迟，按月倒序。
     *
     * @param months 向前统计的月数，钳制为 0~12；{@code <=0} 时返回空集合
     * @return 每行含 usage_month 及 LLM 聚合指标；有未知费用时该行 total_cost 为 null
     */
    @Override
    public List<Map<String, Object>> aggregateLlmByMonth(int months) {
        if (!allTenants) TenantScope.require();
        return aggregateLlmByPeriod(
                monthsBefore(months), "usage_month", time -> YearMonth.from(time).toString());
    }

    /**
     * Embedding 用量概览：调用数、估算 token 总数、向量总数与平均延迟。
     *
     * <p>估算 token 与向量数取自 extInfo 的 estimatedTokens/vectorCount，
     * 缺失按 0 计；窗口钳制为 366 天。Embedding 不计费用。
     *
     * @param days 向前统计的天数，上限 366
     * @return 含 total_calls、total_estimated_tokens、total_vectors、avg_latency_ms 的概览
     */
    @Override
    public Map<String, Object> getEmbeddingOverview(int days) {
        if (!allTenants) TenantScope.require();
        UsageMetrics metrics = new UsageMetrics();
        for (UsageRecordDO record : safeRecords(selectEmbeddingRecordsSince(daysBefore(days)))) {
            metrics.addEmbedding(record, parseExtInfo(record));
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total_calls", metrics.calls);
        result.put("total_estimated_tokens", metrics.totalEstimatedTokens);
        result.put("total_vectors", metrics.totalVectors);
        result.put("avg_latency_ms", metrics.averageLatency());
        return result;
    }

    /**
     * 汇总指定租户今日（本地时区零点至今）LLM 调用的总 token，供日配额判定。
     *
     * <p>单租户模式要求目标租户与当前 TenantScope 一致；token 只读 extInfo 的
     * totalTokens，字段缺失或记录无 extInfo 时按 0 计，不回退结构化 token 列。
     *
     * @param tenantId 目标租户，不能为 null
     * @return 今日 LLM 总 token，无记录时为 0
     */
    @Override
    public Long sumLlmTodayTokensByTenantId(TenantId tenantId) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (!allTenants) TenantScope.requireMatches(tenantId);
        return safeRecords(
                        usageRecordMapper.selectLlmTodayByTenantId(
                                tenantId.value(), LocalDate.now().atStartOfDay()))
                .stream()
                .mapToLong(
                        record ->
                                longValue(
                                        "totalTokens",
                                        record.getId(),
                                        parseExtInfo(record).get("totalTokens")))
                .sum();
    }

    /**
     * 校验写入记录的租户归属字段：record 非空、tenantId/userId 为正、
     * sourceType/sourceId 非空（后者是幂等唯一键的一部分），不满足抛
     * IllegalArgumentException。
     *
     * @param record 待校验的用量记录
     */
    private static void validateTenantScopedRecord(UsageRecordBO record) {
        if (record == null) {
            throw new IllegalArgumentException("usage record must not be null");
        }
        if (record.getTenantId() == null || record.getTenantId() <= 0) {
            throw new IllegalArgumentException("usage record tenantId must be positive");
        }
        if (record.getUserId() == null || record.getUserId() <= 0) {
            throw new IllegalArgumentException("usage record userId must be positive");
        }
        if (record.getSourceType() == null
                || record.getSourceType().isBlank()
                || record.getSourceId() == null
                || record.getSourceId().isBlank()) {
            throw new IllegalArgumentException("usage record sourceType and sourceId are required");
        }
    }

    private List<UsageRecordDO> selectRecordsSince(LocalDateTime start) {
        return allTenants
                ? usageRecordMapper.selectAllRecordsSince(start)
                : usageRecordMapper.selectRecordsSince(start, currentTenantValue());
    }

    private List<UsageRecordDO> selectLlmRecordsSince(LocalDateTime start) {
        return allTenants
                ? usageRecordMapper.selectAllLlmRecordsSince(start)
                : usageRecordMapper.selectLlmRecordsSince(start, currentTenantValue());
    }

    private List<UsageRecordDO> selectEmbeddingRecordsSince(LocalDateTime start) {
        return allTenants
                ? usageRecordMapper.selectAllEmbeddingRecordsSince(start)
                : usageRecordMapper.selectEmbeddingRecordsSince(start, currentTenantValue());
    }

    private long currentTenantValue() {
        return TenantScope.require().value();
    }

    private List<Map<String, Object>> aggregateLlmByPeriod(
            LocalDateTime start, String keyName, Function<LocalDateTime, String> keyFunction) {
        Map<String, UsageMetrics> groups = new TreeMap<>(Comparator.reverseOrder());
        for (UsageRecordDO record : safeRecords(selectLlmRecordsSince(start))) {
            if (record.getCreateTime() == null) {
                continue;
            }
            groups.computeIfAbsent(
                            keyFunction.apply(record.getCreateTime()),
                            ignored -> new UsageMetrics())
                    .addLlm(record, parseExtInfo(record));
        }
        List<Map<String, Object>> result = new ArrayList<>(groups.size());
        groups.forEach(
                (key, metrics) -> {
                    Map<String, Object> row = metrics.toLlmRow();
                    row.put(keyName, key);
                    result.add(row);
                });
        return result;
    }

    private List<Map<String, Object>> aggregateRecords(
            List<UsageRecordDO> records,
            String keyName,
            Function<LocalDateTime, String> keyFunction) {
        Map<String, AggregateRow> groups = new TreeMap<>(Comparator.reverseOrder());
        for (UsageRecordDO record : records) {
            if (record == null || record.getCreateTime() == null) continue;
            String key = keyFunction.apply(record.getCreateTime());
            String usageType = record.getUsageType();
            String groupKey = key + '\u0000' + (usageType == null ? "" : usageType);
            AggregateRow row =
                    groups.computeIfAbsent(groupKey, ignored -> new AggregateRow(key, usageType));
            row.calls++;
            if (record.getLatencyMs() != null) {
                row.latencyTotal += record.getLatencyMs();
                row.latencySamples++;
            }
        }
        List<Map<String, Object>> result = new ArrayList<>(groups.size());
        groups.forEach(
                (ignored, row) -> {
                    Map<String, Object> values = new LinkedHashMap<>();
                    values.put(keyName, row.periodKey);
                    values.put("usage_type", row.usageType);
                    values.put("call_count", row.calls);
                    values.put(
                            "avg_latency_ms",
                            row.latencySamples == 0
                                    ? null
                                    : row.latencyTotal / (double) row.latencySamples);
                    result.add(values);
                });
        return result;
    }

    /**
     * 按期聚合的中间行：一个周期 + 用量类型分组的调用数与延迟累计，
     * 平均延迟只对有 latencyMs 的记录求平均，无样本时为 null。
     */
    private static final class AggregateRow {
        private final String periodKey;
        /** 用量类型（LLM/EMBEDDING 等），与周期共同构成聚合分组。 */
        private final String usageType;
        /** 该分组的调用次数。 */
        private long calls;
        /** 该分组有延迟样本记录的延迟总和（毫秒）。 */
        private long latencyTotal;
        /** 该分组中 latencyMs 非空的样本数，平均延迟的分母。 */
        private long latencySamples;

        private AggregateRow(String periodKey, String usageType) {
            this.periodKey = periodKey;
            this.usageType = usageType;
        }
    }

    /**
     * 概览类聚合的单次查询窗口上限：366 天。窗口计算统一经此处钳制，
     * 调用方传入再大的范围也不会触发无界全表扫描进内存。
     */
    private static final int MAX_OVERVIEW_DAYS = 366;
    private static final int MAX_OVERVIEW_WEEKS = 52;
    private static final int MAX_OVERVIEW_MONTHS = 12;

    private LocalDateTime daysBefore(int days) {
        return LocalDateTime.now().minusDays(Math.min(Math.max(0, days), MAX_OVERVIEW_DAYS));
    }

    private boolean usesPortableAggregation() {
        return dialect.kind() == JdbcDialect.Kind.POSTGRESQL
                || dialect.kind() == JdbcDialect.Kind.MYSQL;
    }

    private LocalDateTime weeksBefore(int weeks) {
        return LocalDateTime.now().minusWeeks(Math.min(Math.max(0, weeks), MAX_OVERVIEW_WEEKS));
    }

    private LocalDateTime monthsBefore(int months) {
        return LocalDateTime.now().minusMonths(Math.min(Math.max(0, months), MAX_OVERVIEW_MONTHS));
    }

    private String weekKey(LocalDateTime time) {
        LocalDate date = time.toLocalDate();
        return String.format(
                Locale.ROOT,
                "%04d-%02d",
                date.get(ISO_WEEK.weekBasedYear()),
                date.get(ISO_WEEK.weekOfWeekBasedYear()));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseExtInfo(UsageRecordDO record) {
        String extInfo = record.getExtInfo();
        if (extInfo == null || extInfo.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> values = JSONUtils.getObjectMapper().readValue(extInfo, Map.class);
            return values == null ? Map.of() : values;
        } catch (Exception exception) {
            log.warn("Ignoring malformed usage extInfo for record {}", record.getId(), exception);
            return Map.of();
        }
    }

    private static List<Map<String, Object>> safeRows(List<Map<String, Object>> rows) {
        return rows == null ? List.of() : rows;
    }

    private static List<UsageRecordDO> safeRecords(List<UsageRecordDO> records) {
        return records == null ? List.of() : records;
    }

    private static String textValue(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private static long longValue(String field, String recordId, Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException malformed) {
            log.warn(
                    "Malformed usage numeric field treated as 0: field={}, recordId={}, value={}",
                    field,
                    recordId,
                    abbreviate(value),
                    malformed);
            return 0L;
        }
    }

    private static Object valueIgnoreCase(Map<String, Object> values, String key) {
        if (values.containsKey(key)) {
            return values.get(key);
        }
        return values.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private static BigDecimal decimalValue(String field, String recordId, Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException malformed) {
            log.warn(
                    "Malformed usage decimal field treated as unknown: field={}, recordId={},"
                            + " value={}",
                    field,
                    recordId,
                    abbreviate(value),
                    malformed);
            return null;
        }
    }

    private static String abbreviate(Object value) {
        String text = String.valueOf(value);
        return text.length() <= 64 ? text : text.substring(0, 64) + "...";
    }

    /**
     * 一组用量记录的内存聚合指标（调用数、延迟、token、费用）。
     *
     * <p>LLM 费用口径：extInfo 带 costKnown 时以其为准；历史记录无该字段时，
     * 本地定价估算出的 0 元、以及 CONVERSATION_GENERATION 来源的费用视为未知。
     * 未知费用的调用只计入 unknownCostCalls，且使汇总 total_cost 输出 null。
     * Embedding 只累计 estimatedTokens 与 vectorCount，不计费用。
     */
    private static class UsageMetrics {
        private long calls;
        /** latencyMs 非空的样本数，平均延迟的分母。 */
        private long latencySamples;
        /** 有延迟样本记录的延迟总和（毫秒）。 */
        private long totalLatency;
        /** LLM 总 token（extInfo totalTokens，缺失时 input+output）。 */
        private long totalTokens;
        /** Embedding 估算 token 总数。 */
        private long totalEstimatedTokens;
        /** Embedding 生成的向量总数。 */
        private long totalVectors;
        /** 已知费用调用的费用合计；存在未知费用时对外输出 null。 */
        private BigDecimal totalCost = BigDecimal.ZERO;
        private long unknownCostCalls;

        void addLlm(UsageRecordDO record, Map<String, Object> extInfo) {
            addLatency(record);
            long recordTokens =
                    extInfo.containsKey("totalTokens")
                            ? longValue("totalTokens", record.getId(), extInfo.get("totalTokens"))
                            : longValue("inputTokens", record.getId(), record.getInputTokens())
                                    + longValue(
                                            "outputTokens",
                                            record.getId(),
                                            record.getOutputTokens());
            totalTokens += recordTokens;
            BigDecimal recordCost = decimalValue("cost", record.getId(), extInfo.get("cost"));
            boolean legacyFallbackPrice =
                    !extInfo.containsKey("costKnown")
                            && recordTokens > 0
                            && recordCost != null
                            && BigDecimal.ZERO.compareTo(recordCost) == 0
                            && "local-model-pricing"
                                    .equalsIgnoreCase(
                                            String.valueOf(extInfo.get("pricingVersion")));
            boolean costKnown =
                    extInfo.containsKey("costKnown")
                            ? booleanValue(extInfo.get("costKnown"))
                            : recordCost != null
                                    && !legacyFallbackPrice
                                    && !"CONVERSATION_GENERATION"
                                            .equalsIgnoreCase(
                                                    String.valueOf(extInfo.get("sourceType")));
            if (costKnown && recordCost != null) {
                totalCost = totalCost.add(recordCost);
            } else {
                unknownCostCalls++;
            }
        }

        void addEmbedding(UsageRecordDO record, Map<String, Object> extInfo) {
            addLatency(record);
            totalEstimatedTokens +=
                    longValue("estimatedTokens", record.getId(), extInfo.get("estimatedTokens"));
            totalVectors += longValue("vectorCount", record.getId(), extInfo.get("vectorCount"));
        }

        private void addLatency(UsageRecordDO record) {
            calls++;
            if (record.getLatencyMs() != null) {
                totalLatency += record.getLatencyMs();
                latencySamples++;
            }
        }

        Double averageLatency() {
            return latencySamples == 0 ? null : totalLatency / (double) latencySamples;
        }

        long totalTokens() {
            return totalTokens;
        }

        Map<String, Object> toLlmRow() {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("call_count", calls);
            row.put("total_tokens", totalTokens);
            row.put("total_cost", unknownCostCalls == 0 ? totalCost : null);
            row.put("unknown_cost_calls", unknownCostCalls);
            row.put("avg_latency_ms", averageLatency());
            return row;
        }
    }

    private static boolean booleanValue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    /** 按平台 + 模型分组的 LLM 聚合指标，在通用指标上附带平台与模型名。 */
    private static final class ModelMetrics extends UsageMetrics {
        private final String platform;
        /** 模型名，extInfo 缺失时为 UNKNOWN。 */
        private final String model;

        private ModelMetrics(String platform, String model) {
            this.platform = platform;
            this.model = model;
        }
    }
}
