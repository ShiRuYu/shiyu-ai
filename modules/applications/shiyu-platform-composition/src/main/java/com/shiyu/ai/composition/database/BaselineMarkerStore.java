package com.shiyu.ai.composition.database;

import java.sql.Connection;

/**
 * 基线版本标记（{@code COMMON_SCHEMA_BASELINE} 表唯一行）的读写。
 *
 * <p>标记表只有一行（ID=1）：基线版本号 + 种子档案。启动时靠它判断库是全新、已是当前基线、
 * 还是落后需要迁移。
 */
final class BaselineMarkerStore {

    /** 标记行。 */
    record BaselineMarker(String version, String seedProfile) {}

    private final String baselineTable;

    BaselineMarkerStore(String baselineTable) {
        this.baselineTable = baselineTable;
    }

    BaselineMarker readMarker(Connection connection) throws Exception {
        try (var statement = connection.createStatement();
                var resultSet =
                        statement.executeQuery(
                                "SELECT BASELINE_VERSION, SEED_PROFILE FROM " + baselineTable)) {
            if (!resultSet.next()) {
                throw new IllegalStateException("Database baseline marker table is empty");
            }
            String version = resultSet.getString(1);
            String profile = resultSet.getString(2);
            if (resultSet.next()) {
                throw new IllegalStateException(
                        "Database baseline marker must contain exactly one row");
            }
            return new BaselineMarker(version, profile);
        }
    }

    void insertMarker(Connection connection, String version, String seedProfile) throws Exception {
        try (var statement =
                connection.prepareStatement(
                        "INSERT INTO "
                                + baselineTable
                                + " (ID, BASELINE_VERSION, SEED_PROFILE) VALUES (1, ?, ?)")) {
            statement.setString(1, version);
            statement.setString(2, seedProfile);
            statement.executeUpdate();
        }
    }

    /** 迁移完成一步后把标记版本号推进一步；调用方负责事务边界。 */
    void updateVersion(Connection connection, int version) throws Exception {
        try (var statement =
                connection.prepareStatement(
                        "UPDATE " + baselineTable + " SET BASELINE_VERSION=? WHERE ID=1")) {
            statement.setString(1, String.valueOf(version));
            if (statement.executeUpdate() != 1) {
                throw new IllegalStateException("Database baseline marker is missing");
            }
        }
    }

    /** 把标记版本号解析为整数；空值、空白或非数字返回 empty，调用方按“不支持的基线”处理。 */
    static java.util.OptionalInt parseVersion(String version) {
        if (version == null || version.isBlank()) {
            return java.util.OptionalInt.empty();
        }
        try {
            return java.util.OptionalInt.of(Integer.parseInt(version.trim()));
        } catch (NumberFormatException notNumeric) {
            return java.util.OptionalInt.empty();
        }
    }

    /** 版本/种子档案与当前基线对不上、且无法通过迁移解决时的错误；消息保留“手动重建”提示。 */
    static IllegalStateException unsupportedBaseline(
            BaselineMarker marker, String expectedVersion, String expectedSeedProfile) {
        return new IllegalStateException(
                "Unsupported database baseline: version="
                        + marker.version()
                        + ", seedProfile="
                        + marker.seedProfile()
                        + "; expected version="
                        + expectedVersion
                        + ", seedProfile="
                        + expectedSeedProfile
                        + "; manual rebuild required");
    }
}
