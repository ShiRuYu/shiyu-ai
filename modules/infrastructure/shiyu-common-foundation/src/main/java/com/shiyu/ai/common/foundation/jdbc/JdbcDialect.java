package com.shiyu.ai.common.foundation.jdbc;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import javax.sql.DataSource;

/**
 * 数据库 SQL 方言适配：识别 PostgreSQL/MySQL/H2，生成各方言的 upsert 与重试时间表达式。
 *
 * <p>表名/列名只接受 {@code [A-Za-z][A-Za-z0-9_]*} 标识符，防止拼接 SQL 注入；
 * 未识别的产品按 H2/UNKNOWN 的 MERGE 语法兜底。
 */
public final class JdbcDialect {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");

    /** 识别出的数据库种类。 */
    private final Kind kind;

    private JdbcDialect(Kind kind) {
        this.kind = kind;
    }

    /**
     * 从数据源连接的数据库产品元数据识别 SQL 方言，不对连接故障猜测方言。
     *
     * @param jdbc 提供待检测数据源的 JDBC 模板
     * @return 与数据库产品对应的方言，未识别的产品标记为 UNKNOWN
     * @throws IllegalStateException 缺少数据源或无法读取数据库元数据时抛出
     */
    public static JdbcDialect detect(JdbcTemplate jdbc) {
        Objects.requireNonNull(jdbc, "JdbcTemplate must not be null");
        DataSource dataSource = jdbc.getDataSource();
        if (dataSource == null) {
            throw new IllegalStateException("DataSource is required to detect database dialect");
        }
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            return fromProduct(product);
        } catch (SQLException exception) {
            throw new IllegalStateException("Failed to detect database dialect", exception);
        }
    }

    /**
     * 按数据库产品名识别方言（小写后子串匹配 postgres/mysql/h2）。
     *
     * @param product JDBC 元数据中的数据库产品名，可为 null
     * @return 对应方言，未识别时为 UNKNOWN
     */
    public static JdbcDialect fromProduct(String product) {
        String normalized = product == null ? "" : product.toLowerCase(Locale.ROOT);
        if (normalized.contains("postgres")) return new JdbcDialect(Kind.POSTGRESQL);
        if (normalized.contains("mysql")) return new JdbcDialect(Kind.MYSQL);
        if (normalized.contains("h2")) return new JdbcDialect(Kind.H2);
        return new JdbcDialect(Kind.UNKNOWN);
    }

    /** 本方言的数据库种类。 */
    public Kind kind() {
        return kind;
    }

    /**
     * 生成“插入或冲突更新”SQL：PostgreSQL 用 ON CONFLICT、MySQL 用 ON DUPLICATE KEY
     * UPDATE、其余用 MERGE INTO ... KEY。PostgreSQL 无更新列时 DO NOTHING，
     * MySQL 无更新列时以 {@code 1=1} 占位实现忽略冲突。
     *
     * @param table 表名，须为合法标识符
     * @param columns 插入列名列表，须为合法标识符
     * @param valuesSql VALUES 括号内的值表达式，如 {@code ?, ?}，原样拼接
     * @param conflictColumns 冲突判定列（唯一键列）
     * @param updateColumns 冲突时用新值覆盖的列，可为空
     * @return 拼装好的 upsert SQL
     * @throws IllegalArgumentException 表名/列名不是合法标识符时抛出
     */
    public String upsert(
            String table,
            List<String> columns,
            String valuesSql,
            List<String> conflictColumns,
            List<String> updateColumns) {
        identifier(table);
        identifiers(columns);
        identifiers(conflictColumns);
        identifiers(updateColumns);
        Objects.requireNonNull(valuesSql, "valuesSql must not be null");
        String columnSql = String.join(", ", columns);
        String conflictSql = String.join(", ", conflictColumns);
        if (kind == Kind.POSTGRESQL) {
            if (updateColumns.isEmpty()) {
                return "INSERT INTO "
                        + table
                        + " ("
                        + columnSql
                        + ") VALUES ("
                        + valuesSql
                        + ") ON CONFLICT ("
                        + conflictSql
                        + ") DO NOTHING";
            }
            String updates =
                    updateColumns.stream()
                            .map(column -> column + "=EXCLUDED." + column)
                            .reduce((left, right) -> left + ", " + right)
                            .orElseThrow();
            return "INSERT INTO "
                    + table
                    + " ("
                    + columnSql
                    + ") VALUES ("
                    + valuesSql
                    + ") ON CONFLICT ("
                    + conflictSql
                    + ") DO UPDATE SET "
                    + updates;
        }
        if (kind == Kind.MYSQL) {
            String updates =
                    updateColumns.stream()
                            .map(column -> column + "=VALUES(" + column + ")")
                            .reduce((left, right) -> left + ", " + right)
                            .orElse("1=1");
            return "INSERT INTO "
                    + table
                    + " ("
                    + columnSql
                    + ") VALUES ("
                    + valuesSql
                    + ") ON DUPLICATE KEY UPDATE "
                    + updates;
        }
        return "MERGE INTO "
                + table
                + " ("
                + columnSql
                + ") KEY("
                + conflictSql
                + ") VALUES ("
                + valuesSql
                + ")";
    }

    /**
     * 生成指数退避的下次重试时间表达式：当前时间加 2^attempts 秒，各方言语法不同。
     *
     * @param attemptsColumn 记录已重试次数的列名，须为合法标识符
     * @return 可直接嵌入 UPDATE SET 的时间表达式
     */
    public String retryTimestampExpression(String attemptsColumn) {
        identifier(attemptsColumn);
        return switch (kind) {
            case POSTGRESQL ->
                    "CURRENT_TIMESTAMP + (POWER(2, " + attemptsColumn + ") * INTERVAL '1 second')";
            case MYSQL ->
                    "DATE_ADD(CURRENT_TIMESTAMP, INTERVAL POWER(2, " + attemptsColumn + ") SECOND)";
            case H2, UNKNOWN ->
                    "DATEADD('SECOND', POWER(2, " + attemptsColumn + "), CURRENT_TIMESTAMP)";
        };
    }

    private static void identifiers(List<String> identifiers) {
        Objects.requireNonNull(identifiers, "identifiers must not be null");
        identifiers.forEach(JdbcDialect::identifier);
    }

    private static void identifier(String identifier) {
        if (identifier == null || !IDENTIFIER.matcher(identifier).matches()) {
            throw new IllegalArgumentException("Unsafe SQL identifier: " + identifier);
        }
    }

    /**
     * 支持识别的数据库种类，未识别为 UNKNOWN。
     */
    public enum Kind {
        H2,
        MYSQL,
        POSTGRESQL,
        UNKNOWN
    }
}
