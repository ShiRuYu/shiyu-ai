package com.shiyu.ai.composition.database;

import com.shiyu.ai.composition.database.BaselineMarkerStore.BaselineMarker;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.Resource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;

/**
 * PostgreSQL 初始化流程：整个初始化在一个事务里（另加 advisory 锁防多实例并发），
 * 全新安装、已安装校验、旧版本迁移都在同一个事务边界内完成。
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

            Set<String> existingTables = context.validator().loadPublicTables(connection);
            boolean freshInstall = existingTables.isEmpty();
            if (freshInstall) {
                installFreshBaseline(connection);
            } else if (existingTables.contains(DatabaseInitializer.BASELINE_TABLE)) {
                resolveExistingBaseline(connection);
                context.ensureEducationBaselinePresent(existingTables);
            } else {
                throw new IllegalStateException(
                        "Refusing to initialize a non-empty PostgreSQL database without "
                                + DatabaseInitializer.BASELINE_TABLE
                                + "; existing tables="
                                + new TreeSet<>(existingTables));
            }

            executePostgresqlUpdates(connection);
            context.assertSchema(connection);
            connection.commit();
            log.info(
                    "PostgreSQL database baseline {} ({}) initialized or validated: {} application tables",
                    DatabaseInitializer.BASELINE_VERSION,
                    DatabaseInitializer.SEED_PROFILE,
                    context.expectedTables().get().size() - 1);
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

    private void installFreshBaseline(Connection connection) throws Exception {
        executePostgresqlResource(
                connection, "classpath:db/baseline/postgresql/schema.sql", "schema");
        if (context.hasEducationBaselineContributor()) {
            executePostgresqlResource(
                    connection,
                    "classpath:db/baseline/postgresql/education-schema.sql",
                    "education schema");
        }
        executePostgresqlResource(
                connection, "classpath:db/baseline/postgresql/seed.sql", "seed");
        if (context.hasEducationBaselineContributor()) {
            executePostgresqlResource(
                    connection,
                    "classpath:db/baseline/postgresql/education-seed.sql",
                    "education seed");
        }
        context.markerStore()
                .insertMarker(
                        connection,
                        DatabaseInitializer.BASELINE_VERSION,
                        DatabaseInitializer.SEED_PROFILE);
        executePostgresqlResource(
                connection,
                "classpath:db/baseline/postgresql/identity-sequences.sql",
                "identity sequence");
    }

    private void resolveExistingBaseline(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement();
                ResultSet markerRow =
                        statement.executeQuery(
                                "SELECT ID FROM "
                                        + DatabaseInitializer.BASELINE_TABLE
                                        + " WHERE ID=1 FOR UPDATE")) {
            if (!markerRow.next()) {
                throw new IllegalStateException("Database baseline marker is missing");
            }
        }
        BaselineMarker marker = context.markerStore().readMarker(connection);
        if (DatabaseInitializer.BASELINE_VERSION.equals(marker.version())
                && DatabaseInitializer.SEED_PROFILE.equals(marker.seedProfile())) {
            return;
        }
        if (!DatabaseInitializer.SEED_PROFILE.equals(marker.seedProfile())) {
            throw BaselineMarkerStore.unsupportedBaseline(
                    marker,
                    DatabaseInitializer.BASELINE_VERSION,
                    DatabaseInitializer.SEED_PROFILE);
        }
        int currentVersion =
                BaselineMarkerStore.parseVersion(marker.version())
                        .orElseThrow(
                                () ->
                                        BaselineMarkerStore.unsupportedBaseline(
                                                marker,
                                                DatabaseInitializer.BASELINE_VERSION,
                                                DatabaseInitializer.SEED_PROFILE));
        int baselineVersion = Integer.parseInt(DatabaseInitializer.BASELINE_VERSION);
        context.migrationRunner()
                .migrate(
                        connection,
                        currentVersion,
                        baselineVersion,
                        context.hasEducationBaselineContributor(),
                        this::executeMigrationScript);
        log.info(
                "PostgreSQL database baseline migrated from version {} to {}",
                currentVersion,
                baselineVersion);
    }

    /**
     * 每次启动都执行的幂等增补：与 H2 共用同一份注册表（此前这里读的是
     * {@code update-manifest.txt}，与 H2 的硬编码列表分开维护，现已删除该文件）。
     */
    private void executePostgresqlUpdates(Connection connection) throws Exception {
        if (!context.hasEducationBaselineContributor()) {
            Set<String> tables = context.validator().loadPublicTables(connection);
            if (tables.stream().anyMatch(table -> table.startsWith("EDU_"))) {
                throw new IllegalStateException(
                        "Education tables exist but no education baseline contributor is active");
            }
        }
        for (BaselineUpdate update :
                BaselineUpdateRegistry.updates(context.hasEducationBaselineContributor())) {
            executePostgresqlResource(connection, update.postgresqlResource(), "update");
        }
    }

    private void executeMigrationScript(
            Connection connection, BaselineUpdate update, String phase) throws Exception {
        executePostgresqlResource(connection, update.postgresqlResource(), phase);
    }

    private void executePostgresqlResource(Connection connection, String location, String phase) {
        Resource resource = context.resourceResolver().getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException(
                    "Missing PostgreSQL database " + phase + " resource: " + location);
        }
        log.info("Executing PostgreSQL database {} resource: {}", phase, location);
        try (var input = resource.getInputStream()) {
            String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            for (String statementSql : PostgresqlScriptExecutor.splitStatements(sql)) {
                try (Statement statement = connection.createStatement()) {
                    statement.execute(statementSql);
                }
            }
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Failed to execute PostgreSQL database " + phase + " resource: " + location,
                    exception);
        }
    }
}
