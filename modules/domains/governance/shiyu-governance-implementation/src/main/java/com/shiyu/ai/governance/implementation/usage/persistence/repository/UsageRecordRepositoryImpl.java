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
 * 负责 用量 Record 的持久化查询、保存和删除，并维护数据访问边界。
 */
@Slf4j
@Component
@Primary
public class UsageRecordRepositoryImpl implements UsageRecordRepository {

    /**
     * ISO_WEEK 属性，保存当前对象中的业务数据或协作依赖。
     */
    private static final WeekFields ISO_WEEK = WeekFields.ISO;

    /**
     * usageRecordMapper 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final UsageRecordMapper usageRecordMapper;
    /**
     * modelCatalog 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final ModelCatalogPort modelCatalog;
    /**
     * dialect 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final JdbcDialect dialect;
    private final boolean allTenants;

    /**
     * 处理用量记录repositoryimpl。
     *
     * @param usageRecordMapper usageRecordMapper 参数。
     * @param modelCatalog modelCatalog 参数。
     *
     * @return 处理结果。
     */
    public UsageRecordRepositoryImpl(
            UsageRecordMapper usageRecordMapper, ModelCatalogPort modelCatalog) {
        this(usageRecordMapper, modelCatalog, JdbcDialect.fromProduct("H2"), false);
    }

    /**
     * 执行 用量 Record 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param usageRecordMapper 用于完成本次业务处理的 usageRecordMapper 参数。
     * @param modelCatalog 用于完成本次业务处理的 modelCatalog 参数。
     * @param dataSource 用于完成本次业务处理的 dataSource 参数。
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
     * 创建或保存 用量 Record 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param record 用于完成本次业务处理的 record 参数。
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
     * 创建或保存 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param record 用于完成本次业务处理的 record 参数。
     * @return 返回本次条件判断是否成立。
     */
    @Override
    public boolean insertIfAbsent(UsageRecordBO record) {
        try {
            insert(record);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    /**
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param days 用于完成本次业务处理的 days 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param weeks 用于完成本次业务处理的 weeks 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param months 用于完成本次业务处理的 months 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 查询 用量 Record 相关业务数据，并返回处理结果。
     *
     * <p>只统计最近 {@code days} 天内的记录；窗口上限 366 天，token / 费用等
     * 口径与原来一致，只是不再全表扫描。
     *
     * @param days 向前统计的天数。
     * @return 返回 用量 Record 相关操作生成的结果数据。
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
        result.put("total_calls", longValue(valueIgnoreCase(raw, "total_calls")));
        result.put("total_tokens", llmOverview.get("total_tokens"));
        result.put("total_cost", llmOverview.get("total_cost"));
        result.put("unknown_cost_calls", llmOverview.get("unknown_cost_calls"));
        result.put("avg_latency_ms", valueIgnoreCase(raw, "avg_latency_ms"));
        result.put("platform_count", modelCatalog.countEnabledPlatforms());
        result.put("model_count", modelCatalog.countEnabledModels());
        return result;
    }

    /**
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * <p>只统计最近 {@code days} 天内的记录；窗口上限 366 天，分组与排序口径与原来一致。
     *
     * @param days 向前统计的天数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param days 用于完成本次业务处理的 days 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<Map<String, Object>> aggregateLlmByDay(int days) {
        if (!allTenants) TenantScope.require();
        return aggregateLlmByPeriod(
                daysBefore(days), "usage_date", time -> time.toLocalDate().toString());
    }

    /**
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param weeks 用于完成本次业务处理的 weeks 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<Map<String, Object>> aggregateLlmByWeek(int weeks) {
        if (!allTenants) TenantScope.require();
        return aggregateLlmByPeriod(weeksBefore(weeks), "usage_week", this::weekKey);
    }

    /**
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param months 用于完成本次业务处理的 months 参数。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<Map<String, Object>> aggregateLlmByMonth(int months) {
        if (!allTenants) TenantScope.require();
        return aggregateLlmByPeriod(
                monthsBefore(months), "usage_month", time -> YearMonth.from(time).toString());
    }

    /**
     * 查询 用量 Record 相关业务数据，并返回处理结果。
     *
     * <p>只统计最近 {@code days} 天内的记录；窗口上限 366 天。
     *
     * @param days 向前统计的天数。
     * @return 返回 用量 Record 相关操作生成的结果数据。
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
     * 执行 用量 Record 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回 用量 Record 相关操作生成的结果数据。
     */
    @Override
    public Long sumLlmTodayTokensByTenantId(TenantId tenantId) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (!allTenants) TenantScope.requireMatches(tenantId);
        return safeRecords(
                        usageRecordMapper.selectLlmTodayByTenantId(
                                tenantId.value(), LocalDate.now().atStartOfDay()))
                .stream()
                .map(this::parseExtInfo)
                .mapToLong(extInfo -> longValue(extInfo.get("totalTokens")))
                .sum();
    }

    /**
     * 校验租户scoped记录。
     *
     * @param record record 参数。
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
     * 实现 Aggregate Row 相关的业务处理、协作逻辑或基础设施能力。
     */
    private static final class AggregateRow {
        private final String periodKey;
        /**
         * 用量类型，表示当前对象中的对应属性。
         */
        private final String usageType;
        /**
         * calls 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long calls;
        /**
         * latencyTotal 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long latencyTotal;
        /**
         * latencySamples 属性，保存当前对象中的业务数据或协作依赖。
         */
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

    private static long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ignored) {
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

    private static BigDecimal decimalValue(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return new BigDecimal(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 实现 用量 Metrics 相关的业务处理、协作逻辑或基础设施能力。
     */
    private static class UsageMetrics {
        private long calls;
        /**
         * latencySamples 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long latencySamples;
        /**
         * totalLatency 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long totalLatency;
        /**
         * totalTokens 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long totalTokens;
        /**
         * totalEstimatedTokens 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long totalEstimatedTokens;
        /**
         * totalVectors 属性，保存当前对象中的业务数据或协作依赖。
         */
        private long totalVectors;
        /**
         * totalCost 属性，保存当前对象中的业务数据或协作依赖。
         */
        private BigDecimal totalCost = BigDecimal.ZERO;
        private long unknownCostCalls;

        void addLlm(UsageRecordDO record, Map<String, Object> extInfo) {
            addLatency(record);
            long recordTokens =
                    extInfo.containsKey("totalTokens")
                            ? longValue(extInfo.get("totalTokens"))
                            : longValue(record.getInputTokens())
                                    + longValue(record.getOutputTokens());
            totalTokens += recordTokens;
            BigDecimal recordCost = decimalValue(extInfo.get("cost"));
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
            totalEstimatedTokens += longValue(extInfo.get("estimatedTokens"));
            totalVectors += longValue(extInfo.get("vectorCount"));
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

    /**
     * 实现 模型 Metrics 相关的业务处理、协作逻辑或基础设施能力。
     */
    private static final class ModelMetrics extends UsageMetrics {
        private final String platform;
        /**
         * model 属性，保存当前对象中的业务数据或协作依赖。
         */
        private final String model;

        private ModelMetrics(String platform, String model) {
            this.platform = platform;
            this.model = model;
        }
    }
}
