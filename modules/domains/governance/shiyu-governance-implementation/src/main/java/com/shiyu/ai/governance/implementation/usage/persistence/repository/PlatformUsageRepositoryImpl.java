package com.shiyu.ai.governance.implementation.usage.persistence.repository;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.governance.implementation.usage.persistence.mapper.UsageRecordMapper;
import com.shiyu.ai.governance.implementation.usage.port.repository.PlatformUsageRepository;
import com.shiyu.ai.model.contract.api.ModelCatalogPort;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;

/**
 * 全平台（跨租户）用量统计仓储，只读。
 *
 * <p>内部以 allTenants=true 复用 {@link UsageRecordRepositoryImpl} 的同一套聚合
 * 实现，但不要求 TenantScope、查询不带租户过滤；与租户侧仓储严格区分，
 * 只能供平台管理统计使用。
 */
@Component
public final class PlatformUsageRepositoryImpl
        implements PlatformUsageRepository {

    private final UsageRecordRepositoryImpl queries;

    /**
     * 创建平台统计仓储。
     *
     * @param usageRecordMapper 用量记录映射器。
     * @param modelCatalog 模型目录。
     * @param dataSource 用量数据库数据源。
     */
    @Autowired
    public PlatformUsageRepositoryImpl(
            UsageRecordMapper usageRecordMapper,
            ModelCatalogPort modelCatalog,
            @Qualifier("agentDataSource") DataSource dataSource) {
        queries = new UsageRecordRepositoryImpl(
                usageRecordMapper,
                modelCatalog,
                JdbcDialect.detect(new JdbcTemplate(dataSource)),
                true);
    }

    @Override
    public Map<String, Object> getOverview(int days) { return queries.getOverview(days); }
    @Override
    public Map<String, Object> getOverview() { return queries.getOverview(); }
    @Override
    public List<Map<String, Object>> aggregateByDay(int days) { return queries.aggregateByDay(days); }
    @Override
    public List<Map<String, Object>> aggregateByWeek(int weeks) { return queries.aggregateByWeek(weeks); }
    @Override
    public List<Map<String, Object>> aggregateByMonth(int months) { return queries.aggregateByMonth(months); }
    @Override
    public List<Map<String, Object>> aggregateByModel(int days) { return queries.aggregateByModel(days); }
    @Override
    public List<Map<String, Object>> aggregateByModel() { return queries.aggregateByModel(); }
    @Override
    public List<Map<String, Object>> aggregateLlmByDay(int days) { return queries.aggregateLlmByDay(days); }
    @Override
    public List<Map<String, Object>> aggregateLlmByWeek(int weeks) { return queries.aggregateLlmByWeek(weeks); }
    @Override
    public List<Map<String, Object>> aggregateLlmByMonth(int months) { return queries.aggregateLlmByMonth(months); }
    @Override
    public Map<String, Object> getEmbeddingOverview(int days) { return queries.getEmbeddingOverview(days); }
    @Override
    public Map<String, Object> getEmbeddingOverview() { return queries.getEmbeddingOverview(); }
}
