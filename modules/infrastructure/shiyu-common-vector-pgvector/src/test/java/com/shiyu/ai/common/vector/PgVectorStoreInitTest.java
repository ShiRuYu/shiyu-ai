package com.shiyu.ai.common.vector;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.vector.implementation.PgVectorStore;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

/**
 * 验证 PgVectorStore 初始化时机：构造只校验不访问数据库，DDL 同一 DataSource + 维度
 * 只跑一次且在独立事务提交后才登记（外层事务回滚不撤销 DDL），
 * drop（rebuild）不先建表且表不存在视为已删除。
 */
class PgVectorStoreInitTest {

    @Test
    void constructorOnlyValidatesWithoutTouchingDatabase() {
        JdbcTemplate jdbc = mockJdbcTemplate();

        new PgVectorStore(jdbc, "tenant/1", 3);

        verify(jdbc, never()).execute(anyString());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
        verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
        verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class), any(), any(), any());
    }

    @Test
    void initRunsDdlOncePerDataSourceAndDimension() {
        JdbcTemplate jdbc = mockJdbcTemplate();

        new PgVectorStore(jdbc, "tenant/1", 3).init();
        new PgVectorStore(jdbc, "tenant/2", 3).init();

        // advisory lock + 建表 + 建索引只在第一次 init 执行；
        // 第二个实例只做本命名空间的维度校验查询。
        verify(jdbc, times(3)).execute(anyString());
        verify(jdbc, times(1)).queryForObject(anyString(), eq(Boolean.class));
        verify(jdbc, times(2))
                .queryForObject(anyString(), eq(Integer.class), any(), any(), any());
    }

    @Test
    void failedInitIsNotRegisteredAndCanRetry() {
        JdbcTemplate jdbc = mockJdbcTemplate();
        when(jdbc.queryForObject(anyString(), eq(Boolean.class)))
                .thenReturn(Boolean.FALSE, Boolean.TRUE);
        PgVectorStore store = new PgVectorStore(jdbc, "tenant/1", 3);

        assertThatThrownBy(store::init)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("extension 'vector'");
        // 扩展装好后重试同一实例可成功，失败的一次没有被登记为已初始化。
        store.init();
        store.init();
    }

    @Test
    void ddlCommitsIndependentlyOfOuterTransactionRollback() throws Exception {
        // 外层事务与 DDL 使用不同连接：DDL 须以 REQUIRES_NEW 独立提交，
        // 外层回滚不得撤销建表，更不得留下「已登记但表不存在」的状态。
        DataSource dataSource = mock(DataSource.class);
        Connection outerConnection = mock(Connection.class);
        Connection schemaConnection = mock(Connection.class);
        when(dataSource.getConnection()).thenReturn(outerConnection, schemaConnection);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(dataSource);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(Boolean.TRUE);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any()))
                .thenReturn(0);
        PgVectorStore store = new PgVectorStore(jdbc, "tenant/1", 3);

        TransactionTemplate outer =
                new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        outer.executeWithoutResult(
                status -> {
                    store.init();
                    status.setRollbackOnly();
                });

        // DDL 连接已提交、外层连接已回滚；登记与已提交的 DDL 一致，
        // 后续实例 init 不再重复跑 DDL（advisory lock + 建表 + 建索引共 3 次 execute）。
        verify(schemaConnection, times(1)).commit();
        verify(outerConnection, times(1)).rollback();
        new PgVectorStore(jdbc, "tenant/2", 3).init();
        verify(jdbc, times(3)).execute(anyString());
    }

    @Test
    void rebuildWithoutInitToleratesMissingTable() {
        JdbcTemplate jdbc = mockJdbcTemplate();
        when(jdbc.update(anyString(), eq("tenant/1")))
                .thenThrow(
                        new BadSqlGrammarException(
                                "delete",
                                "DELETE FROM shiyu_vector_item WHERE vector_namespace = ?",
                                new SQLException(
                                        "relation \"shiyu_vector_item\" does not exist",
                                        "42P01")));

        // drop 路径不 init、不建表：表不存在视为已删除，不抛异常。
        new PgVectorStore(jdbc, "tenant/1", 3).rebuild();

        verify(jdbc, never()).execute(anyString());
        verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class));
    }

    /** 桩 JdbcTemplate：扩展已安装、命名空间无维度冲突行，事务走 mock 连接。 */
    private JdbcTemplate mockJdbcTemplate() {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        try {
            when(dataSource.getConnection()).thenReturn(connection);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to stub DataSource", exception);
        }
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.getDataSource()).thenReturn(dataSource);
        when(jdbc.queryForObject(anyString(), eq(Boolean.class))).thenReturn(Boolean.TRUE);
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(), any(), any()))
                .thenReturn(0);
        return jdbc;
    }
}
