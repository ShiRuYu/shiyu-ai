package com.shiyu.ai.common.vector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.factory.VectorStoreFactory;
import com.shiyu.ai.common.vector.model.VectorRecord;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.util.Map;

import javax.sql.DataSource;

/**
 * 验证向量存储工厂：pgvector 需要 JDBC 基础设施、无租户范围时失败而非回退全局命名空间、按当前租户隔离且跨租户命名空间不同。
 */
class VectorStoreFactoryTest {

    @Test
    void pgvectorRequiresJdbcInfrastructure() {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setDimension(3);

        assertThatThrownBy(() -> VectorStoreFactory.create("pgvector", properties))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JdbcTemplate");
    }

    @Test
    void pgvectorWithoutTenantScopeFailsInsteadOfFallingBackToGlobalNamespace() {
        TenantScope.clear();
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setDimension(3);
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

        assertThatThrownBy(
                        () ->
                                VectorStoreFactory.create(
                                        "pgvector", properties, jdbcTemplate))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tenant scope");
    }

    @Test
    void pgvectorStoreIsScopedToCurrentTenant() {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setDimension(3);
        JdbcTemplate jdbcTemplate = mockJdbcTemplate();

        TenantScope.withTenant(
                new TenantId(7L),
                () -> {
                    try (VectorStore store =
                            VectorStoreFactory.create("pgvector", properties, jdbcTemplate)) {
                        assertThat(store.type()).isEqualTo("pgvector");
                        store.upsert(
                                new VectorRecord("v1", new float[] {1F, 0F, 0F}, Map.of()));
                    }
                    return null;
                });

        // upsert 时绑定的第一个参数就是 PgVectorStore 的 vector_namespace。
        verify(jdbcTemplate)
                .update(anyString(), eq("tenant/7"), any(), any(), any(), any());
    }

    @Test
    void pgvectorNamespacesDifferAcrossTenants() {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setDimension(3);
        JdbcTemplate jdbcTemplate = mockJdbcTemplate();

        TenantScope.withTenant(
                new TenantId(7L),
                () -> {
                    try (VectorStore store =
                            VectorStoreFactory.create("pgvector", properties, jdbcTemplate)) {
                        store.upsert(
                                new VectorRecord("v1", new float[] {1F, 0F, 0F}, Map.of()));
                    }
                    return null;
                });
        TenantScope.withTenant(
                new TenantId(8L),
                () -> {
                    try (VectorStore store =
                            VectorStoreFactory.create("pgvector", properties, jdbcTemplate)) {
                        store.upsert(
                                new VectorRecord("v1", new float[] {1F, 0F, 0F}, Map.of()));
                    }
                    return null;
                });

        verify(jdbcTemplate, times(1))
                .update(anyString(), eq("tenant/7"), any(), any(), any(), any());
        verify(jdbcTemplate, times(1))
                .update(anyString(), eq("tenant/8"), any(), any(), any(), any());
    }

    /**
     * 桩一个能让 PgVectorStore 初始化通过的 JdbcTemplate：数据源与连接只走
     * TransactionTemplate 的提交路径，扩展检查返回已安装、命名空间内无维度冲突行。
     */
    private JdbcTemplate mockJdbcTemplate() {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        try {
            when(dataSource.getConnection()).thenReturn(connection);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to stub DataSource", exception);
        }
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.getDataSource()).thenReturn(dataSource);
        when(jdbcTemplate.queryForObject(anyString(), eq(Boolean.class)))
                .thenReturn(Boolean.TRUE);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(), any(), any()))
                .thenReturn(0);
        return jdbcTemplate;
    }
}
