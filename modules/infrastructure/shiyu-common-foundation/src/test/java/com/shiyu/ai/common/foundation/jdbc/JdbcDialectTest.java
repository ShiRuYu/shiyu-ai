package com.shiyu.ai.common.foundation.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.AbstractDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

/**
 * 验证 JDBC 方言探测与渲染：连接失败不猜测、无数据源报错、各厂商 upsert 与重试时间戳渲染、不可信标识符被拒。
 */
class JdbcDialectTest {

    @Test
    void refusesToGuessDialectWhenConnectionFails() {
        SQLException failure = new SQLException("Database unavailable");
        JdbcTemplate jdbc = new JdbcTemplate(new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                throw failure;
            }

            @Override
            public Connection getConnection(String username, String password) throws SQLException {
                return getConnection();
            }
        });

        assertThatThrownBy(() -> JdbcDialect.detect(jdbc))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("database dialect")
                .hasCause(failure);
    }

    @Test
    void requiresDataSourceForDialectDetection() {
        assertThatThrownBy(() -> JdbcDialect.detect(new JdbcTemplate()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DataSource");
    }

    @Test
    void rendersVendorSpecificUpsertStatements() {
        List<String> columns = List.of("ID", "VALUE");
        List<String> keys = List.of("ID");
        List<String> updates = List.of("VALUE");

        assertThat(
                        JdbcDialect.fromProduct("PostgreSQL")
                                .upsert("example", columns, "?, ?", keys, updates))
                .contains("ON CONFLICT (ID) DO UPDATE SET VALUE=EXCLUDED.VALUE");
        assertThat(
                        JdbcDialect.fromProduct("MySQL")
                                .upsert("example", columns, "?, ?", keys, updates))
                .contains("ON DUPLICATE KEY UPDATE VALUE=VALUES(VALUE)");
        assertThat(JdbcDialect.fromProduct("H2").upsert("example", columns, "?, ?", keys, updates))
                .startsWith("MERGE INTO example");
    }

    @Test
    void rejectsUntrustedIdentifiers() {
        assertThatThrownBy(
                        () ->
                                JdbcDialect.fromProduct("PostgreSQL")
                                        .upsert(
                                                "example;drop",
                                                List.of("ID"),
                                                "?",
                                                List.of("ID"),
                                                List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rendersRetryTimestampForEachDatabase() {
        assertThat(JdbcDialect.fromProduct("PostgreSQL").retryTimestampExpression("ATTEMPTS"))
                .contains("INTERVAL '1 second'");
        assertThat(JdbcDialect.fromProduct("MySQL").retryTimestampExpression("ATTEMPTS"))
                .contains("DATE_ADD");
        assertThat(JdbcDialect.fromProduct("H2").retryTimestampExpression("ATTEMPTS"))
                .contains("DATEADD");
    }
}
