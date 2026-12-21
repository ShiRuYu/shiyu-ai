package com.shiyu.ai.common.mybatis.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.mybatisflex.core.transaction.TransactionContext;
import com.mybatisflex.core.transaction.TransactionalManager;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.util.UUID;

/**
 * 验证单连接池下桥接事务管理器让 JdbcTemplate 与 MyBatis-Flex 共用一条连接：
 * 事务内 Jdbc 查询与 Flex 持有连接同源、嵌套参与不借第二条、提交落库、回滚丢弃、
 * REQUIRES_NEW 挂起恢复后外层上下文仍在。
 */
class FlexAwareDataSourceTransactionManagerTest {

    private HikariDataSource singleConnectionPool() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(
                "jdbc:h2:mem:flex_tx_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;MODE=MySQL");
        config.setUsername("sa");
        config.setPassword("");
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(5_000);
        return new HikariDataSource(config);
    }

    @Test
    void jdbcAndFlexShareSingleConnectionInsideTransaction() throws Exception {
        try (HikariDataSource dataSource = singleConnectionPool()) {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("CREATE TABLE probe (id INT PRIMARY KEY, name VARCHAR(64))");
            FlexAwareDataSourceTransactionManager manager =
                    new FlexAwareDataSourceTransactionManager(dataSource);
            TransactionTemplate transactions = new TransactionTemplate(manager);

            transactions.executeWithoutResult(
                    status -> {
                        jdbc.update("INSERT INTO probe VALUES (1, 'a')");
                        // Flex 侧（Mapper 经 FlexDataSource）取到的必须是同一条连接，
                        // 否则单连接池下这里会等第二条连接直到超时。
                        String xid = TransactionContext.getXID();
                        assertNotNull(xid);
                        Connection flexConnection =
                                TransactionalManager.getConnection(xid, "agent");
                        assertNotNull(flexConnection);
                        try (var statement =
                                        flexConnection.prepareStatement(
                                                "SELECT name FROM probe WHERE id = 1");
                                var rows = statement.executeQuery()) {
                            // 同一连接能看到事务内未提交写入。
                            org.junit.jupiter.api.Assertions.assertTrue(rows.next());
                            assertEquals("a", rows.getString(1));
                        } catch (Exception exception) {
                            throw new IllegalStateException(exception);
                        }
                        // 嵌套参与同一事务，不借第二条连接。
                        transactions.executeWithoutResult(
                                inner -> jdbc.update("INSERT INTO probe VALUES (2, 'b')"));
                    });

            assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM probe", Integer.class));
            assertNull(TransactionContext.getXID());
        }
    }

    @Test
    void rollbackDiscardsWritesAndReturnsConnection() {
        try (HikariDataSource dataSource = singleConnectionPool()) {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("CREATE TABLE probe (id INT PRIMARY KEY)");
            TransactionTemplate transactions =
                    new TransactionTemplate(
                            new FlexAwareDataSourceTransactionManager(dataSource));

            assertThrows(
                    IllegalStateException.class,
                    () ->
                            transactions.executeWithoutResult(
                                    status -> {
                                        jdbc.update("INSERT INTO probe VALUES (1)");
                                        throw new IllegalStateException("boom");
                                    }));

            // 连接已归还池中，后续查询不阻塞且回滚生效。
            assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM probe", Integer.class));
            assertNull(TransactionContext.getXID());
        }
    }

    @Test
    void requiresNewSuspendsAndResumesFlexContext() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(
                "jdbc:h2:mem:flex_tx_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;MODE=MySQL");
        config.setUsername("sa");
        config.setPassword("");
        config.setMaximumPoolSize(2);
        config.setConnectionTimeout(5_000);
        try (HikariDataSource dataSource = new HikariDataSource(config)) {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            jdbc.execute("CREATE TABLE probe (id INT PRIMARY KEY)");
            FlexAwareDataSourceTransactionManager manager =
                    new FlexAwareDataSourceTransactionManager(dataSource);
            TransactionTemplate outer = new TransactionTemplate(manager);
            DefaultTransactionDefinition requiresNew = new DefaultTransactionDefinition();
            requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            TransactionTemplate inner = new TransactionTemplate(manager, requiresNew);

            outer.executeWithoutResult(
                    status -> {
                        String outerXid = TransactionContext.getXID();
                        jdbc.update("INSERT INTO probe VALUES (1)");
                        inner.executeWithoutResult(
                                innerStatus -> {
                                    org.junit.jupiter.api.Assertions.assertNotEquals(
                                            outerXid, TransactionContext.getXID());
                                    jdbc.update("INSERT INTO probe VALUES (2)");
                                });
                        assertEquals(outerXid, TransactionContext.getXID());
                    });

            assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM probe", Integer.class));
            assertNull(TransactionContext.getXID());
        }
    }
}
