package com.shiyu.ai.composition.database;

import java.sql.Connection;
import java.util.List;

/**
 * 基线迁移执行器：按注册表把数据库从当前版本一步步升到基线版本。
 *
 * <p>本类不管理事务、不感知方言：脚本执行交给调用方提供的 {@link MigrationScriptExecutor}
 * （H2 用 {@code ScriptUtils}，PostgreSQL 用 {@code PostgresqlScriptExecutor}），事务边界
 * 由调用方控制（H2 流程每次迁移单独开事务，PostgreSQL 流程整个初始化在一个事务里）。
 * 每完成一步迁移就立即更新标记版本号，迁移中途失败或进程崩溃后，下次启动从未完成的版本继续。
 */
final class DatabaseMigrationRunner {

    /** 执行一条增补脚本；由各方言的初始化流程提供。 */
    @FunctionalInterface
    interface MigrationScriptExecutor {
        void execute(Connection connection, BaselineUpdate update, String phase) throws Exception;
    }

    private final BaselineMarkerStore markerStore;

    DatabaseMigrationRunner(BaselineMarkerStore markerStore) {
        this.markerStore = markerStore;
    }

    /**
     * 依次执行 {@code currentVersion} 到 {@code baselineVersion} 之间的全部迁移，返回升级后的版本号。
     *
     * @throws IllegalStateException 当前版本高于基线版本，或区间内有未登记的迁移
     */
    int migrate(
            Connection connection,
            int currentVersion,
            int baselineVersion,
            boolean educationEnabled,
            MigrationScriptExecutor executor)
            throws Exception {
        List<BaselineMigration> pending =
                BaselineMigrationRegistry.pendingMigrations(currentVersion, baselineVersion);
        int version = currentVersion;
        for (BaselineMigration migration : pending) {
            for (BaselineUpdate update : migration.updates()) {
                if (update.educationOnly() && !educationEnabled) {
                    continue;
                }
                executor.execute(
                        connection, update, "migration to baseline " + migration.targetVersion());
            }
            markerStore.updateVersion(connection, migration.targetVersion());
            version = migration.targetVersion();
        }
        return version;
    }
}
