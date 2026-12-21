package com.shiyu.ai.composition.database;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

/**
 * PostgreSQL 数据初始化：整个初始化在一个事务里（另加 advisory 锁防多实例并发），
 * 每次启动依次执行建表、种子、增补与 identity 序列同步，全部幂等，重启复用已有数据。
 *
 * <p>不做数据版本检测：空库被完整建好，已有库只补缺失的表与种子行，已存在的种子行不覆盖。
 * 脚本与旧数据不兼容时事务回滚并启动失败，由用户手动删除旧数据后重启，不做自动迁移或修复。
 */
@Slf4j
final class PostgresqlBaselineInstaller {

    private final BaselineInstallContext context;

    PostgresqlBaselineInstaller(BaselineInstallContext context) {
        this.context = context;
    }

    void initialize(Connection connection) throws Exception {
        boolean originalAutoCommit = connection.getAutoCommit();
        int originalIsolation = connection.getTransactionIsolation();
        try {
            if (originalIsolation != Connection.TRANSACTION_READ_COMMITTED) {
                connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            }
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SET LOCAL search_path TO public");
                statement.execute("SELECT pg_advisory_xact_lock(746821044, 4)");
            }

            context.executeResources(
                    connection,
                    List.of("classpath:db/baseline/postgresql/schema.sql"),
                    "schema");
            if (context.educationEnabled()) {
                context.executeResources(
                        connection,
                        List.of("classpath:db/baseline/postgresql/education-schema.sql"),
                        "education schema");
            }
            context.executeResources(
                    connection, List.of("classpath:db/baseline/postgresql/seed.sql"), "seed");
            if (context.educationEnabled()) {
                context.executeResources(
                        connection,
                        List.of("classpath:db/baseline/postgresql/education-seed.sql"),
                        "education seed");
            }
            context.executeResources(connection, context.updateResources(true), "update");
            // 显式种子 ID 写入后把 identity 序列推进到不小于现有最大值，避免后续自增撞键；
            // 脚本只向前推进，不回退已有序列。
            context.executeResources(
                    connection,
                    List.of("classpath:db/baseline/postgresql/identity-sequences.sql"),
                    "identity sequence");
            connection.commit();
            log.info("PostgreSQL database initialization completed; existing data reused");
        } catch (Exception failure) {
            SqlTransactions.rollbackQuietly(connection, failure);
            throw failure;
        } finally {
            if (!connection.isClosed()) {
                connection.setAutoCommit(originalAutoCommit);
                if (connection.getTransactionIsolation() != originalIsolation) {
                    connection.setTransactionIsolation(originalIsolation);
                }
            }
        }
    }
}
