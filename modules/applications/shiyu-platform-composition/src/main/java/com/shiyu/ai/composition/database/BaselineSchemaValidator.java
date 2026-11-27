package com.shiyu.ai.composition.database;

import java.sql.Connection;
import java.sql.ResultSet;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * 基线 schema 校验：库里的表与关键列是否与当前基线一致。
 *
 * <p>校验是 fail-closed 的：缺表、缺列、多出未知表都会让启动失败。基础设施表、增补脚本创建的表
 * 与 education 表（由 contributor 决定是否启用）不在“多出未知表”的判定里。
 */
final class BaselineSchemaValidator {

    /**
     * 基线新增的关键列；缺失即说明库是旧版本且未经过迁移，启动必须失败而不是静默带病运行。
     * 末尾的提示保留“手动重建”，因为列缺失且无对应迁移时确实只能手动处理。
     */
    private static final Set<String> REQUIRED_COLUMNS =
            Set.of(
                    "AUTH_USER.EMAIL_VERIFIED",
                    "MODEL_AI_PLATFORM.ADAPTER_TYPE",
                    "CHAT_IDEMPOTENCY_KEY.FINGERPRINT",
                    "GOVERNANCE_QUOTA_TENANT.TENANT_ID",
                    "GOVERNANCE_QUOTA_TENANT.DAY_START",
                    "GOVERNANCE_QUOTA_TENANT.MINUTE_START_EPOCH_SECOND",
                    "GOVERNANCE_QUOTA_TENANT.TOKENS_USED",
                    "GOVERNANCE_QUOTA_TENANT.TOKENS_RESERVED",
                    "GOVERNANCE_QUOTA_TENANT.REQUESTS_THIS_MINUTE",
                    "GOVERNANCE_QUOTA_TENANT.ACTIVE_RESERVATIONS",
                    "GOVERNANCE_QUOTA_RESERVATION.ID",
                    "GOVERNANCE_QUOTA_RESERVATION.TENANT_ID",
                    "GOVERNANCE_QUOTA_RESERVATION.REFERENCE_KEY",
                    "GOVERNANCE_QUOTA_RESERVATION.RESERVED_ON_DATE",
                    "GOVERNANCE_QUOTA_RESERVATION.ESTIMATED_TOKENS",
                    "GOVERNANCE_QUOTA_RESERVATION.STATUS",
                    "GOVERNANCE_QUOTA_RESERVATION.CREATED_AT_EPOCH_MILLIS",
                    "GOVERNANCE_QUOTA_RESERVATION.EXPIRES_AT_EPOCH_MILLIS",
                    "CHAT_GENERATION_POSTPROCESSING.GENERATION_ID",
                    "CHAT_GENERATION_POSTPROCESSING.TENANT_ID",
                    "CHAT_GENERATION_POSTPROCESSING.OWNER_USER_ID",
                    "CHAT_GENERATION_POSTPROCESSING.QUOTA_ACTION",
                    "CHAT_GENERATION_POSTPROCESSING.USAGE_ACTION",
                    "CHAT_GENERATION_POSTPROCESSING.QUOTA_DONE",
                    "CHAT_GENERATION_POSTPROCESSING.USAGE_DONE",
                    "CHAT_GENERATION_POSTPROCESSING.ATTEMPTS",
                    "CHAT_GENERATION_POSTPROCESSING.NEXT_ATTEMPT_AT",
                    "CHAT_GENERATION_POSTPROCESSING.CLAIM_TOKEN",
                    "CHAT_GENERATION_POSTPROCESSING.CLAIMED_UNTIL",
                    "CHAT_GENERATION_POSTPROCESSING.CREATED_AT");

    Set<String> loadPublicTables(Connection connection) throws Exception {
        Set<String> tables = new HashSet<>();
        String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
        String catalog = connection.getCatalog();
        try (ResultSet resultSet =
                connection.getMetaData().getTables(null, null, "%", new String[] {"TABLE"})) {
            while (resultSet.next()) {
                String schema = resultSet.getString("TABLE_SCHEM");
                if (isApplicationSchema(product, schema, catalog)) {
                    tables.add(resultSet.getString("TABLE_NAME").toUpperCase(Locale.ROOT));
                }
            }
        }
        return tables;
    }

    void assertExpectedTables(Set<String> actualTables, Set<String> expectedTables) {
        Set<String> missing = new TreeSet<>(expectedTables);
        missing.removeAll(actualTables);
        Set<String> unexpected = new TreeSet<>(actualTables);
        unexpected.removeAll(expectedTables);
        unexpected.removeAll(BaselineResourceCatalog.INFRASTRUCTURE_TABLES);
        unexpected.removeAll(BaselineResourceCatalog.UPDATE_TABLES);
        unexpected.removeIf(table -> table.startsWith("EDU_"));
        if (!missing.isEmpty() || !unexpected.isEmpty()) {
            throw new IllegalStateException(
                    "Database schema does not match baseline; missing="
                            + missing
                            + ", unexpected="
                            + unexpected);
        }
    }

    void assertExpectedColumns(Connection connection) throws Exception {
        Set<String> foundColumns = new HashSet<>();
        String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
        String catalog = connection.getCatalog();
        try (ResultSet resultSet = connection.getMetaData().getColumns(null, null, "%", "%")) {
            while (resultSet.next()) {
                String tableCatalog = resultSet.getString("TABLE_CAT");
                String tableSchema = resultSet.getString("TABLE_SCHEM");
                boolean applicationSchema =
                        product.contains("mysql")
                                ? catalog != null && catalog.equalsIgnoreCase(tableCatalog)
                                : isApplicationSchema(product, tableSchema, catalog);
                if (!applicationSchema) {
                    continue;
                }
                foundColumns.add(
                        (resultSet.getString("TABLE_NAME")
                                        + "."
                                        + resultSet.getString("COLUMN_NAME"))
                                .toUpperCase(Locale.ROOT));
            }
        }
        Set<String> missingColumns = new TreeSet<>(REQUIRED_COLUMNS);
        missingColumns.removeAll(foundColumns);
        if (!missingColumns.isEmpty()) {
            throw new IllegalStateException(
                    "Database schema does not match baseline; missing="
                            + missingColumns
                            + "; manual rebuild required");
        }
    }

    private boolean isApplicationSchema(String product, String schema, String catalog) {
        if (product.contains("h2")) {
            return "PUBLIC".equalsIgnoreCase(schema);
        }
        if (product.contains("postgresql")) {
            return "public".equalsIgnoreCase(schema);
        }
        if (product.contains("mysql")) {
            return schema == null
                    || schema.isBlank()
                    || (catalog != null && catalog.equalsIgnoreCase(schema));
        }
        return schema == null || schema.isBlank();
    }
}
