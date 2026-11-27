package com.shiyu.ai.composition.database;

import com.shiyu.ai.composition.database.BaselineMarkerStore.BaselineMarker;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** H2 初始化流程：全新安装、已安装校验、旧版本迁移、每次启动的幂等增补。 */
@Slf4j
final class H2BaselineInitializer {

    private final BaselineInstallContext context;

    H2BaselineInitializer(BaselineInstallContext context) {
        this.context = context;
    }

    void initialize(Connection connection) throws Exception {
        Set<String> existingTables = context.validator().loadPublicTables(connection);

        Set<String> legacyModelTables = new TreeSet<>(existingTables);
        legacyModelTables.retainAll(Set.of("AGENT_AI_" + "PLATFORM", "AGENT_AI_" + "MODEL"));
        if (!legacyModelTables.isEmpty()) {
            throw new IllegalStateException(
                    "Legacy model tables detected: "
                            + legacyModelTables
                            + "; manual rebuild required for baseline "
                            + DatabaseInitializer.BASELINE_VERSION);
        }

        if (existingTables.contains(DatabaseInitializer.BASELINE_TABLE)) {
            resolveExistingBaseline(connection);
            context.ensureEducationBaselinePresent(
                    context.validator().loadPublicTables(connection));
            installPermissionUpdates(connection);
            context.assertSchema(connection);
            log.info(
                    "Database baseline {} ({}) is installed; initialization skipped;"
                            + " permission updates checked",
                    DatabaseInitializer.BASELINE_VERSION,
                    DatabaseInitializer.SEED_PROFILE);
            return;
        }
        if (!existingTables.isEmpty()) {
            throw new IllegalStateException(
                    "Refusing to initialize a non-empty database without "
                            + DatabaseInitializer.BASELINE_TABLE
                            + "; existing tables="
                            + new TreeSet<>(existingTables));
        }

        installFreshBaseline(connection);
        installPermissionUpdates(connection);
        context.assertSchema(connection);
        log.info(
                "Database baseline {} ({}) installed successfully: {} application tables",
                DatabaseInitializer.BASELINE_VERSION,
                DatabaseInitializer.SEED_PROFILE,
                context.expectedTables().get().size() - 1);
    }

    /**
     * 已有 marker 的库：版本与种子档案都对得上就直接放行；种子档案对不上无法迁移；
     * 版本落后则按注册表依次迁移到当前基线。
     */
    private void resolveExistingBaseline(Connection connection) throws Exception {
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
        SqlTransactions.runInTransaction(
                connection,
                () ->
                        context.migrationRunner()
                                .migrate(
                                        connection,
                                        currentVersion,
                                        baselineVersion,
                                        context.hasEducationBaselineContributor(),
                                        this::executeMigrationScript));
        log.info(
                "Database baseline migrated from version {} to {}",
                currentVersion,
                baselineVersion);
    }

    private void installFreshBaseline(Connection connection) throws Exception {
        boolean originalAutoCommit = connection.getAutoCommit();
        try {
            connection.setAutoCommit(true);
            executeResources(connection, context.schemaResources().get(), "schema");
            context.validator()
                    .assertExpectedTables(
                            context.validator().loadPublicTables(connection),
                            context.expectedTables().get());

            connection.setAutoCommit(false);
            executeResources(connection, context.seedResources().get(), "seed");
            context.markerStore()
                    .insertMarker(
                            connection,
                            DatabaseInitializer.BASELINE_VERSION,
                            DatabaseInitializer.SEED_PROFILE);
            connection.commit();
        } catch (Exception initializationFailure) {
            SqlTransactions.rollbackQuietly(connection, initializationFailure);
            throw initializationFailure;
        } finally {
            if (!connection.isClosed()) {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }

    /**
     * 每次启动都执行的幂等增补：按注册表顺序跑增补脚本（未启用 education 时跳过 education 脚本）。
     * 先对 marker 行加行锁，多实例启动时串行执行，避免分配相同的权限 ID。
     */
    private void installPermissionUpdates(Connection connection) throws Exception {
        SqlTransactions.runInTransaction(
                connection,
                () -> {
                    try (Statement statement = connection.createStatement();
                            ResultSet marker =
                                    statement.executeQuery(
                                            "SELECT ID FROM "
                                                    + DatabaseInitializer.BASELINE_TABLE
                                                    + " WHERE ID=1 FOR UPDATE")) {
                        if (!marker.next()) {
                            throw new IllegalStateException(
                                    "Database baseline marker is missing");
                        }
                    }
                    List<String> updateResources =
                            BaselineUpdateRegistry.updates(
                                            context.hasEducationBaselineContributor())
                                    .stream()
                                    .map(BaselineUpdate::h2Resource)
                                    .toList();
                    executeResources(connection, updateResources, "permission update");
                });
    }

    private void executeMigrationScript(
            Connection connection, BaselineUpdate update, String phase) throws Exception {
        executeResources(connection, List.of(update.h2Resource()), phase);
    }

    private void executeResources(Connection connection, List<String> locations, String phase) {
        for (String location : locations) {
            Resource resource = context.resourceResolver().getResource(location);
            if (!resource.exists()) {
                throw new IllegalStateException(
                        "Missing database " + phase + " resource: " + location);
            }
            log.info("Executing database {} resource: {}", phase, location);
            ScriptUtils.executeSqlScript(
                    connection, new EncodedResource(resource, StandardCharsets.UTF_8));
        }
    }
}
