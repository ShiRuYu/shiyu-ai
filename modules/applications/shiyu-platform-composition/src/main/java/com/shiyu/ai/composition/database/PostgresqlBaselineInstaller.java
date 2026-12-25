package com.shiyu.ai.composition.database;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

/**
 * PostgreSQL 数据初始化：整个初始化在一个事务里（另加 advisory 锁防多实例并发），
 * 每次启动依次执行建表、种子、增补与 identity 序列同步，全部幂等，重启复用已有数据。
 *
 * <p>仓库只保留 H2 一份脚本：这里读取与 H2 流程同一批资源（建表/种子清单含 education
 * contributor 贡献，增补走同一注册表），经 {@link H2ToPostgresqlConverter} 运行时转换为
 * PostgreSQL 方言后执行，不再有离线生成的第二份文件。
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

            List<String> schemaSources =
                    context.readResources(context.schemaResources().get(), "schema");
            context.executeSql(
                    connection,
                    H2ToPostgresqlConverter.schemaSql(schemaSources),
                    "classpath:db/baseline/h2/schema (converted)",
                    "schema");
            context.executeConvertedResources(
                    connection,
                    context.seedResources().get(),
                    "seed",
                    H2ToPostgresqlConverter::convert);
            context.executeConvertedResources(
                    connection,
                    context.updateResources(),
                    "update",
                    H2ToPostgresqlConverter::convertUpdate);
            // 显式种子 ID 写入后把 identity 序列推进到不小于现有最大值，避免后续自增撞键；
            // 脚本只向前推进，不回退已有序列。
            context.executeSql(
                    connection,
                    H2ToPostgresqlConverter.identitySequenceSql(schemaSources),
                    "identity sequences (generated)",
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
