package com.shiyu.ai.composition.database;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 幂等执行初始化脚本：逐句执行，种子行已存在（主键/唯一键冲突）与对象已存在时跳过该句，
 * 其余错误照常抛出。
 *
 * <p>数据初始化不再做版本检测，每次启动都执行建表、种子与增补脚本，靠这里的幂等语义复用已有
 * 数据：已存在的种子行原样保留（用户改过的 admin 密码、菜单、模型配置不会被种子覆盖），
 * 缺失的表与种子行会被补上。脚本与已有数据真正不兼容时启动失败，由用户手动删除旧数据后重启。
 */
@Slf4j
final class IdempotentScriptExecutor {

    /** INSERT 撞主键/唯一键：种子行已存在，跳过即不覆盖。H2 与 PostgreSQL 同为 23505。 */
    private static final Set<String> DUPLICATE_KEY_STATES = Set.of("23505");

    /**
     * CREATE/ALTER 撞已存在对象：H2 表 42S01、索引 42S11、列 42S21；
     * PostgreSQL 表 42P07、对象（索引/触发器等）42710、列 42701。
     */
    private static final Set<String> ALREADY_EXISTS_STATES =
            Set.of("42S01", "42S11", "42S21", "42P07", "42710", "42701");

    private IdempotentScriptExecutor() {}

    /**
     * 逐句执行脚本；可跳过的冲突只回滚到该句的 savepoint，不影响同一事务里的其他语句
     * （PostgreSQL 中一条语句出错会让整个事务进入 aborted 状态，必须靠 savepoint 恢复）。
     */
    static void execute(Connection connection, String script, String location) throws Exception {
        for (String statementSql : splitStatements(script)) {
            String keyword = leadingKeyword(statementSql);
            if (keyword.isEmpty()) {
                continue;
            }
            Savepoint savepoint =
                    connection.getAutoCommit() ? null : connection.setSavepoint();
            try (Statement statement = connection.createStatement()) {
                statement.execute(statementSql);
            } catch (SQLException failure) {
                if (!isIgnorable(keyword, failure)) {
                    throw failure;
                }
                if (savepoint != null) {
                    connection.rollback(savepoint);
                }
                log.debug(
                        "Skipping already-applied initialization statement in {}: {}",
                        location,
                        failure.getMessage());
            } finally {
                if (savepoint != null) {
                    try {
                        connection.releaseSavepoint(savepoint);
                    } catch (SQLException ignored) {
                        // 事务已回滚时 savepoint 失效，释放失败不掩盖原结果。
                    }
                }
            }
        }
    }

    private static boolean isIgnorable(String keyword, SQLException failure) {
        String state = failure.getSQLState();
        if (state == null) {
            return false;
        }
        return switch (keyword) {
            case "INSERT" -> DUPLICATE_KEY_STATES.contains(state);
            case "CREATE", "ALTER" -> ALREADY_EXISTS_STATES.contains(state);
            default -> false;
        };
    }

    /** 取语句首个关键字（跳过行/块注释），用于判定冲突是否可跳过。 */
    private static String leadingKeyword(String statementSql) {
        String sql = statementSql.stripLeading();
        while (sql.startsWith("--") || sql.startsWith("/*")) {
            if (sql.startsWith("--")) {
                int newline = sql.indexOf('\n');
                if (newline < 0) {
                    return "";
                }
                sql = sql.substring(newline + 1).stripLeading();
            } else {
                int end = sql.indexOf("*/");
                if (end < 0) {
                    return "";
                }
                sql = sql.substring(end + 2).stripLeading();
            }
        }
        int end = 0;
        while (end < sql.length() && Character.isLetter(sql.charAt(end))) {
            end++;
        }
        return sql.substring(0, end).toUpperCase(Locale.ROOT);
    }

    static List<String> splitStatements(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder statement = new StringBuilder();
        int index = 0;
        int blockCommentDepth = 0;
        String dollarQuote = null;
        boolean singleQuoted = false;
        boolean escapeString = false;
        boolean doubleQuoted = false;
        boolean lineComment = false;

        while (index < script.length()) {
            char current = script.charAt(index);
            char next = index + 1 < script.length() ? script.charAt(index + 1) : '\0';

            if (lineComment) {
                statement.append(current);
                if (current == '\n') {
                    lineComment = false;
                }
                index++;
                continue;
            }
            if (blockCommentDepth > 0) {
                statement.append(current);
                if (current == '/' && next == '*') {
                    statement.append(next);
                    blockCommentDepth++;
                    index += 2;
                } else if (current == '*' && next == '/') {
                    statement.append(next);
                    blockCommentDepth--;
                    index += 2;
                } else {
                    index++;
                }
                continue;
            }
            if (dollarQuote != null) {
                if (script.startsWith(dollarQuote, index)) {
                    statement.append(dollarQuote);
                    index += dollarQuote.length();
                    dollarQuote = null;
                } else {
                    statement.append(current);
                    index++;
                }
                continue;
            }
            if (singleQuoted) {
                statement.append(current);
                if (escapeString && current == '\\' && next != '\0') {
                    statement.append(next);
                    index += 2;
                } else if (current == '\'' && next == '\'') {
                    statement.append(next);
                    index += 2;
                } else {
                    if (current == '\'') {
                        singleQuoted = false;
                        escapeString = false;
                    }
                    index++;
                }
                continue;
            }
            if (doubleQuoted) {
                statement.append(current);
                if (current == '"' && next == '"') {
                    statement.append(next);
                    index += 2;
                } else {
                    if (current == '"') {
                        doubleQuoted = false;
                    }
                    index++;
                }
                continue;
            }

            if (current == '-' && next == '-') {
                statement.append(current).append(next);
                lineComment = true;
                index += 2;
            } else if (current == '/' && next == '*') {
                statement.append(current).append(next);
                blockCommentDepth = 1;
                index += 2;
            } else if (current == '\'') {
                statement.append(current);
                singleQuoted = true;
                escapeString = index > 0
                        && (script.charAt(index - 1) == 'E' || script.charAt(index - 1) == 'e')
                        && (index < 2 || !isIdentifierPart(script.codePointBefore(index - 1)));
                index++;
            } else if (current == '"') {
                statement.append(current);
                doubleQuoted = true;
                index++;
            } else if (current == '$'
                    && (index == 0 || !isIdentifierPart(script.codePointBefore(index)))) {
                String tag = dollarQuoteTag(script, index);
                if (tag == null) {
                    statement.append(current);
                    index++;
                } else {
                    statement.append(tag);
                    dollarQuote = tag;
                    index += tag.length();
                }
            } else if (current == ';') {
                addStatement(statements, statement);
                index++;
            } else {
                statement.append(current);
                index++;
            }
        }

        if (singleQuoted || doubleQuoted || blockCommentDepth != 0 || dollarQuote != null) {
            throw new IllegalArgumentException("Unterminated quoted value or comment in initialization script");
        }
        addStatement(statements, statement);
        return List.copyOf(statements);
    }

    private static String dollarQuoteTag(String script, int start) {
        int end = script.indexOf('$', start + 1);
        if (end < 0) {
            return null;
        }
        String tag = script.substring(start + 1, end);
        if (!tag.isEmpty()
                && (!isIdentifierStart(tag.charAt(0))
                        || tag.chars().skip(1).anyMatch(character -> !isIdentifierPart(character)))) {
            return null;
        }
        return script.substring(start, end + 1);
    }

    private static boolean isIdentifierStart(char character) {
        return character == '_' || Character.isLetter(character) || character >= 0x80;
    }

    private static boolean isIdentifierPart(int character) {
        return character == '_' || character == '$' || Character.isLetterOrDigit(character) || character >= 0x80;
    }

    private static void addStatement(List<String> statements, StringBuilder statement) {
        String sql = statement.toString().trim();
        if (!sql.isEmpty()) {
            statements.add(sql);
        }
        statement.setLength(0);
    }
}
