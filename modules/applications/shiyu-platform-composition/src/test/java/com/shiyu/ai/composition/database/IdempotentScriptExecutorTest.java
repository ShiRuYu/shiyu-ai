package com.shiyu.ai.composition.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

/** 验证初始化脚本分句器保留字符串、标识符、注释和过程体内的分号，且逐句执行幂等。 */

class IdempotentScriptExecutorTest {

    @Test
    void keepsDollarQuotedProceduralBodiesAsSingleStatements() {
        String script = "CREATE FUNCTION f() RETURNS void LANGUAGE plpgsql AS $body$ "
                + "BEGIN PERFORM 1; PERFORM 2; END; $body$; SELECT 3;";

        assertEquals(
                List.of(
                        "CREATE FUNCTION f() RETURNS void LANGUAGE plpgsql AS $body$ "
                                + "BEGIN PERFORM 1; PERFORM 2; END; $body$",
                        "SELECT 3"),
                IdempotentScriptExecutor.splitStatements(script));
    }

    @Test
    void ignoresSemicolonsInsideStringsIdentifiersAndComments() {
        String script = "SELECT 'a;''b'; -- comment;\n"
                + "SELECT \"semi;\" /* outer; /* nested; */ done */;";

        assertEquals(
                List.of("SELECT 'a;''b'", "-- comment;\nSELECT \"semi;\" /* outer; /* nested; */ done */"),
                IdempotentScriptExecutor.splitStatements(script));
    }

    @Test
    void doesNotTreatDollarInsideAnUnquotedIdentifierAsAQuote() {
        assertEquals(
                List.of("SELECT foo$bar$baz", "SELECT 1"),
                IdempotentScriptExecutor.splitStatements("SELECT foo$bar$baz; SELECT 1;"));
        assertEquals(
                List.of("SELECT foo$$", "SELECT 2"),
                IdempotentScriptExecutor.splitStatements("SELECT foo$$; SELECT 2;"));
    }

    @Test
    void doesNotTreatDollarAfterUnicodeIdentifierContinuationAsAQuote() {
        String script = "SELECT é$tag$; SELECT 2;";

        assertEquals(
                List.of("SELECT é$tag$", "SELECT 2"),
                IdempotentScriptExecutor.splitStatements(script));
    }

    @Test
    void doesNotTreatAnIdentifierEndingInEAsAnEscapeStringPrefix() {
        assertEquals(
                List.of("SELECT custom_e'ends with backslash\\'", "SELECT 2"),
                IdempotentScriptExecutor.splitStatements(
                        "SELECT custom_e'ends with backslash\\'; SELECT 2;"));
    }

    @Test
    void executesIdempotentlyWithoutOverwritingExistingRows() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:idempotent_"
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        String script =
                "CREATE TABLE IF NOT EXISTS T (ID BIGINT PRIMARY KEY, NAME VARCHAR(32));"
                        + "CREATE INDEX IF NOT EXISTS IDX_T_NAME ON T(NAME);"
                        + "INSERT INTO T VALUES (1, 'seed');"
                        + "INSERT INTO T VALUES (2, 'seed-two');";
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            IdempotentScriptExecutor.execute(connection, script, "test.sql");
            connection.commit();
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("UPDATE T SET NAME='user-edited' WHERE ID=1");
                statement.executeUpdate("DELETE FROM T WHERE ID=2");
            }
            connection.commit();

            // 重启重跑：已存在的种子行不覆盖，缺失的种子行补回。
            IdempotentScriptExecutor.execute(connection, script, "test.sql");
            connection.commit();

            try (Statement statement = connection.createStatement();
                    ResultSet rows = statement.executeQuery("SELECT ID, NAME FROM T ORDER BY ID")) {
                rows.next();
                assertEquals("user-edited", rows.getString(2));
                rows.next();
                assertEquals("seed-two", rows.getString(2));
            }
            // 非冲突错误不吞：引用不存在的表必须抛错。
            assertThrows(
                    Exception.class,
                    () ->
                            IdempotentScriptExecutor.execute(
                                    connection,
                                    "INSERT INTO MISSING_TABLE VALUES (1);",
                                    "test.sql"));
            connection.rollback();
        }
    }

    @Test
    void rejectsAnUnterminatedDollarQuote() {
        assertThrows(
                IllegalArgumentException.class,
                () -> IdempotentScriptExecutor.splitStatements("DO $$ BEGIN PERFORM 1;"));
    }
}
