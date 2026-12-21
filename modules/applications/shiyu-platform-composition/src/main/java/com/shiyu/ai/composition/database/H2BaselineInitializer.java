package com.shiyu.ai.composition.database;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * H2 数据初始化：每次启动依次执行建表、种子与增补脚本，全部幂等，重启复用已有数据。
 *
 * <p>不做数据版本检测：空库被完整建好，已有库只补缺失的表与种子行，已存在的种子行不覆盖。
 * 脚本与旧数据不兼容时启动失败，由用户手动删除旧数据后重启，不做自动迁移或修复。
 */
@Slf4j
final class H2BaselineInitializer {

    private final BaselineInstallContext context;

    H2BaselineInitializer(BaselineInstallContext context) {
        this.context = context;
    }

    void initialize(Connection connection) throws Exception {
        boolean originalAutoCommit = connection.getAutoCommit();
        try {
            // H2 的 DDL 本就自动提交；建表脚本带 IF NOT EXISTS，重复执行无副作用。
            connection.setAutoCommit(true);
            context.executeResources(connection, context.schemaResources().get(), "schema");

            // 种子与增补在一个事务里：种子行已存在时逐句跳过，用户数据不被覆盖；
            // 先对默认租户行加行锁，多实例同时启动时串行执行增补，避免分配相同的权限 ID。
            SqlTransactions.runInTransaction(
                    connection,
                    () -> {
                        context.executeResources(
                                connection, context.seedResources().get(), "seed");
                        lockDefaultTenant(connection);
                        context.executeResources(
                                connection, context.updateResources(false), "update");
                    });
            log.info("Database initialization completed; existing data reused");
        } finally {
            if (!connection.isClosed()) {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }

    private void lockDefaultTenant(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement();
                ResultSet tenant =
                        statement.executeQuery(
                                "SELECT ID FROM AUTH_TENANT WHERE ID=1 FOR UPDATE")) {
            if (!tenant.next()) {
                throw new IllegalStateException(
                        "Default tenant seed row is missing after seed execution;"
                                + " delete the old database manually and restart");
            }
        }
    }
}
