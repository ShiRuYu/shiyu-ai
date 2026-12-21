package com.shiyu.ai.common.mybatis.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.junit.jupiter.api.Test;

/** 验证 H2 嵌入式数据源连接池收紧、其他数据库不受影响。 */
class AgentDataSourceConfigurationTest {

    @Test
    void h2FileDatasourceIsTightenedToSingleConnection() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:h2:file:/tmp/shiyu-pool-test;DB_CLOSE_DELAY=-1");
        config.setUsername("sa");
        config.setPassword("");
        config.setMaximumPoolSize(10);
        try (HikariDataSource dataSource = new HikariDataSource(config)) {
            AgentDataSourceConfiguration.tightenEmbeddedH2Pool(
                    dataSource, "jdbc:h2:file:/tmp/shiyu-pool-test;DB_CLOSE_DELAY=-1");
            assertEquals(1, dataSource.getMaximumPoolSize());
            assertEquals(1, dataSource.getMinimumIdle());
            assertEquals(60_000, dataSource.getConnectionTimeout());
        }
    }

    @Test
    void nonH2DatasourceKeepsDefaultPool() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl("jdbc:h2:mem:pool_probe;DB_CLOSE_DELAY=-1");
        config.setUsername("sa");
        config.setPassword("");
        config.setMaximumPoolSize(10);
        try (HikariDataSource dataSource = new HikariDataSource(config)) {
            AgentDataSourceConfiguration.tightenEmbeddedH2Pool(
                    dataSource, "jdbc:postgresql://localhost:5432/shiyu");
            assertEquals(10, dataSource.getMaximumPoolSize());
        }
    }
}
