package com.shiyu.ai.composition.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

/**
 * 验证基线迁移链：按版本顺序执行、每步更新标记、缺口/降级拒绝、education 脚本可跳过。
 */
class DatabaseMigrationRunnerTest {

    @Test
    void migratesFrom3To4InRegistryOrderAndBumpsMarker() throws Exception {
        DataSource dataSource = newDataSource();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        createMarkerTable(jdbc);
        insertMarker(jdbc, "3");
        List<String> executed = new ArrayList<>();
        DatabaseMigrationRunner runner = newRunner();

        int result =
                runner.migrate(
                        dataSource.getConnection(),
                        3,
                        4,
                        true,
                        (connection, update, phase) -> executed.add(update.h2Resource()));

        assertEquals(4, result);
        assertEquals(
                BaselineUpdateRegistry.UPDATES.stream().map(BaselineUpdate::h2Resource).toList(),
                executed);
        assertEquals("4", markerVersion(jdbc));
    }

    @Test
    void skipsEducationUpdatesWhenEducationIsDisabled() throws Exception {
        DataSource dataSource = newDataSource();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        createMarkerTable(jdbc);
        insertMarker(jdbc, "3");
        List<String> executed = new ArrayList<>();
        DatabaseMigrationRunner runner = newRunner();

        int result =
                runner.migrate(
                        dataSource.getConnection(),
                        3,
                        4,
                        false,
                        (connection, update, phase) -> executed.add(update.h2Resource()));

        assertEquals(4, result);
        // 含 2026-12-20 新增的 agent prompt 增补脚本（education 增补仍被跳过）。
        assertEquals(14, executed.size());
        assertTrue(executed.stream().noneMatch(resource -> resource.contains("/education/")));
        assertEquals("4", markerVersion(jdbc));
    }

    @Test
    void isNoopWhenAlreadyAtBaseline() throws Exception {
        DataSource dataSource = newDataSource();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        createMarkerTable(jdbc);
        insertMarker(jdbc, "4");
        List<String> executed = new ArrayList<>();

        int result =
                newRunner()
                        .migrate(
                                dataSource.getConnection(),
                                4,
                                4,
                                true,
                                (connection, update, phase) ->
                                        executed.add(update.h2Resource()));

        assertEquals(4, result);
        assertTrue(executed.isEmpty());
        assertEquals("4", markerVersion(jdbc));
    }

    @Test
    void rejectsDowngradeFromNewerVersion() throws Exception {
        DataSource dataSource = newDataSource();

        IllegalStateException error =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                newRunner()
                                        .migrate(
                                                dataSource.getConnection(),
                                                5,
                                                4,
                                                true,
                                                (connection, update, phase) -> {}));

        assertTrue(error.getMessage().contains("newer"));
        assertTrue(error.getMessage().contains("manual rebuild required"));
    }

    @Test
    void rejectsVersionGapWithoutRegisteredMigration() throws Exception {
        DataSource dataSource = newDataSource();

        IllegalStateException error =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                newRunner()
                                        .migrate(
                                                dataSource.getConnection(),
                                                1,
                                                4,
                                                true,
                                                (connection, update, phase) -> {}));

        assertTrue(error.getMessage().contains("no migration registered"));
        assertTrue(error.getMessage().contains("version 2"));
    }

    @Test
    void pendingMigrationsAreOrderedByTargetVersion() {
        List<BaselineMigration> pending =
                BaselineMigrationRegistry.pendingMigrations(3, 4);

        assertEquals(List.of(4), pending.stream().map(BaselineMigration::targetVersion).toList());
        assertTrue(BaselineMigrationRegistry.pendingMigrations(4, 4).isEmpty());
    }

    private DatabaseMigrationRunner newRunner() {
        return new DatabaseMigrationRunner(
                new BaselineMarkerStore(DatabaseInitializer.BASELINE_TABLE));
    }

    private DataSource newDataSource() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:migration_"
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        return dataSource;
    }

    private void createMarkerTable(JdbcTemplate jdbc) {
        jdbc.execute(
                "CREATE TABLE COMMON_SCHEMA_BASELINE (ID BIGINT PRIMARY KEY, BASELINE_VERSION"
                        + " VARCHAR(32), SEED_PROFILE VARCHAR(64))");
    }

    private void insertMarker(JdbcTemplate jdbc, String version) {
        jdbc.update(
                "INSERT INTO COMMON_SCHEMA_BASELINE (ID, BASELINE_VERSION, SEED_PROFILE)"
                        + " VALUES (1, ?, 'system-ai')",
                version);
    }

    private String markerVersion(JdbcTemplate jdbc) {
        return jdbc.queryForObject(
                "SELECT BASELINE_VERSION FROM COMMON_SCHEMA_BASELINE WHERE ID=1", String.class);
    }
}
