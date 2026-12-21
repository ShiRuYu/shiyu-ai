package com.shiyu.ai.composition.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 验证数据保留清理：每表分批、每批独立事务提交、单表失败不回滚其余表且汇总上抛不静默、
 * 只删过期运维记录、不引用已退役的记忆表。
 */
class DataRetentionServiceTest {

    private static final String[] TIMESTAMPED_TABLES = {
        "agent_node_execution",
        "agent_checkpoint",
        "observation_execution_timeline",
        "agent_execution",
        "observation_audit_log",
        "knowledge_audit_log",
        "governance_usage_record"
    };

    /**
     * 8 张表的删除不再共用一个事务：每批删除都在活动事务里执行且各自提交
     * （8 张表各 1 行过期数据 = 8 批 = 8 次提交），直接调用（无代理）同样如此。
     */
    @Test
    void cleanupCommitsEachTableBatchInItsOwnTransaction() {
        JdbcDataSource dataSource = newDataSource("retention_tx_");
        RecordingJdbcTemplate jdbcTemplate = new RecordingJdbcTemplate(dataSource);
        createOperationalTables(jdbcTemplate);
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        for (String table : TIMESTAMPED_TABLES) {
            insertTimestamped(jdbcTemplate, table, old);
        }
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(old),
                "SUCCEEDED");

        CountingTransactionManager transactionManager =
                new CountingTransactionManager(dataSource);
        DataRetentionService service =
                new DataRetentionService(
                        jdbcTemplate,
                        enabledProperties(),
                        new TransactionTemplateExecutor(transactionManager));
        service.cleanup();

        assertEquals(8, jdbcTemplate.transactionActiveFlags.size());
        assertTrue(
                jdbcTemplate.transactionActiveFlags.stream().allMatch(flag -> flag),
                () -> "every batch delete should run inside a transaction, flags="
                        + jdbcTemplate.transactionActiveFlags);
        assertEquals(
                8,
                transactionManager.commits,
                "each table batch must commit in its own transaction");
        assertEquals(0, count(jdbcTemplate, "agent_execution"));
        assertEquals(0, count(jdbcTemplate, "knowledge_ingestion_job"));
    }

    @Test
    void aFailingTableDoesNotAbortTheRemainingDeletesButIsNotSilent() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Timestamp.class), anyInt()))
                .thenAnswer(
                        invocation -> {
                            String sql = invocation.getArgument(0);
                            if (sql.contains("agent_checkpoint")) {
                                throw new DataRetrievalFailureException("boom");
                            }
                            return 0;
                        });

        DataRetentionProperties properties = new DataRetentionProperties();
        properties.setEnabled(true);

        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                new DataRetentionService(
                                                jdbcTemplate,
                                                properties,
                                                passthroughTransactions())
                                        .cleanup());

        // 单表失败不中断其余 7 张表的删除，但汇总上抛而非只记日志。
        verify(jdbcTemplate)
                .update(contains("agent_node_execution"), any(Timestamp.class), anyInt());
        verify(jdbcTemplate).update(contains("agent_execution"), any(Timestamp.class), anyInt());
        verify(jdbcTemplate)
                .update(contains("knowledge_ingestion_job"), any(Timestamp.class), anyInt());
        assertTrue(failure.getMessage().contains("agent_checkpoint"));
        assertEquals(1, failure.getSuppressed().length);
        assertTrue(failure.getSuppressed()[0] instanceof DataRetrievalFailureException);
    }

    /**
     * 回归旧实现的静默整批回滚：某张表不存在导致删除失败时，其余表已提交的删除
     * 必须保留（旧实现 8 表单事务 + catch 继续，commit 时整批回滚且无异常外抛）。
     */
    @Test
    void aFailingTableDoesNotRollBackOtherTablesOnH2() {
        JdbcDataSource dataSource = newDataSource("retention_fail_");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        createOperationalTables(jdbcTemplate);
        jdbcTemplate.execute("DROP TABLE agent_checkpoint");
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        for (String table : TIMESTAMPED_TABLES) {
            if (!table.equals("agent_checkpoint")) {
                insertTimestamped(jdbcTemplate, table, old);
            }
        }
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(old),
                "SUCCEEDED");

        DataRetentionService service =
                new DataRetentionService(
                        jdbcTemplate,
                        enabledProperties(),
                        new TransactionTemplateExecutor(
                                new DataSourceTransactionManager(dataSource)));

        IllegalStateException failure =
                assertThrows(IllegalStateException.class, service::cleanup);
        assertTrue(failure.getMessage().contains("agent_checkpoint"));
        for (String table : TIMESTAMPED_TABLES) {
            if (!table.equals("agent_checkpoint")) {
                assertEquals(0, count(jdbcTemplate, table), table + " 已提交的删除不应被回滚");
            }
        }
        assertEquals(0, count(jdbcTemplate, "knowledge_ingestion_job"));
    }

    @Test
    void deletesInBatchesUntilExhaustedAndRespectsBatchCap() {
        JdbcDataSource dataSource = newDataSource("retention_batch_");
        RecordingJdbcTemplate jdbcTemplate = new RecordingJdbcTemplate(dataSource);
        createOperationalTables(jdbcTemplate);
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        for (int i = 0; i < 5; i++) {
            insertTimestamped(jdbcTemplate, "agent_execution", old);
        }

        DataRetentionProperties properties = enabledProperties();
        properties.setBatchSize(2);
        DataRetentionService service =
                new DataRetentionService(
                        jdbcTemplate,
                        properties,
                        new TransactionTemplateExecutor(
                                new DataSourceTransactionManager(dataSource)));
        service.cleanup();

        // 5 行、批大小 2：2+2+1 共 3 批删完。
        assertEquals(0, count(jdbcTemplate, "agent_execution"));
        assertEquals(
                3,
                jdbcTemplate.sqls.stream().filter(sql -> sql.contains("agent_execution")).count());

        // 单轮批数上限 1：只删一批 2 行，剩余留到下一轮，不无限占用调度线程。
        for (int i = 0; i < 5; i++) {
            insertTimestamped(jdbcTemplate, "agent_execution", old);
        }
        properties.setMaxBatchesPerTable(1);
        service.cleanup();
        assertEquals(3, count(jdbcTemplate, "agent_execution"));
    }

    @Test
    void removesOnlyExpiredOperationalRecordsOnH2() {
        JdbcDataSource dataSource = newDataSource("retention_");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

        createOperationalTables(jdbcTemplate);
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        Instant current = Instant.now();
        for (String table : TIMESTAMPED_TABLES) {
            insertTimestamped(jdbcTemplate, table, old);
            insertTimestamped(jdbcTemplate, table, current);
        }
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(old),
                "SUCCEEDED");
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(old),
                "RUNNING");
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(current),
                "FAILED");

        new DataRetentionService(
                        jdbcTemplate,
                        enabledProperties(),
                        new TransactionTemplateExecutor(
                                new DataSourceTransactionManager(dataSource)))
                .cleanup();

        for (String table : TIMESTAMPED_TABLES) {
            assertEquals(1, count(jdbcTemplate, table), table);
        }
        assertEquals(2, count(jdbcTemplate, "knowledge_ingestion_job"));
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM knowledge_ingestion_job WHERE job_status = 'RUNNING'",
                        Integer.class));
    }

    @Test
    void doesNotReferenceRetiredMemoryEpisodicTable() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Timestamp.class), anyInt())).thenReturn(0);

        DataRetentionProperties properties = new DataRetentionProperties();
        properties.setEnabled(true);

        new DataRetentionService(jdbcTemplate, properties, passthroughTransactions()).cleanup();

        verify(jdbcTemplate, never())
                .update(contains("memory_episodic_memory"), any(Timestamp.class), anyInt());
    }

    private static JdbcDataSource newDataSource(String prefix) {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:"
                        + prefix
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        return dataSource;
    }

    private static DataRetentionProperties enabledProperties() {
        DataRetentionProperties properties = new DataRetentionProperties();
        properties.setEnabled(true);
        properties.setExecutionDays(1);
        properties.setAuditDays(1);
        properties.setUsageDays(1);
        properties.setTaskDays(1);
        return properties;
    }

    /** 直通事务执行器：直接执行动作（真实事务边界由 H2 用例覆盖）。 */
    @SuppressWarnings("unchecked")
    private static TransactionTemplateExecutor passthroughTransactions() {
        TransactionTemplateExecutor transactions = mock(TransactionTemplateExecutor.class);
        when(transactions.executeNew(any()))
                .thenAnswer(invocation -> ((Supplier<Object>) invocation.getArgument(0)).get());
        return transactions;
    }

    private void createOperationalTables(JdbcTemplate jdbcTemplate) {
        for (String table : TIMESTAMPED_TABLES) {
            jdbcTemplate.execute(
                    "CREATE TABLE "
                            + table
                            + " (id BIGINT AUTO_INCREMENT PRIMARY KEY, create_time TIMESTAMP)");
        }
        jdbcTemplate.execute(
                "CREATE TABLE knowledge_ingestion_job (id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                        + "create_time TIMESTAMP, job_status VARCHAR(32))");
    }

    private void insertTimestamped(JdbcTemplate jdbcTemplate, String table, Instant createTime) {
        jdbcTemplate.update(
                "INSERT INTO " + table + " (create_time) VALUES (?)", Timestamp.from(createTime));
    }

    private int count(JdbcTemplate jdbcTemplate, String table) {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    /** 记录每次 update 的 SQL 与调用时是否处于活动事务中的 JdbcTemplate。 */
    private static class RecordingJdbcTemplate extends JdbcTemplate {
        final List<Boolean> transactionActiveFlags = new ArrayList<>();
        final List<String> sqls = new ArrayList<>();

        RecordingJdbcTemplate(javax.sql.DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public int update(String sql, Object... args) throws DataAccessException {
            // 只记录清理删除，建表/插数走 execute 与同名 update 时以 DELETE 前缀区分。
            if (sql.startsWith("DELETE")) {
                sqls.add(sql);
                transactionActiveFlags.add(
                        TransactionSynchronizationManager.isActualTransactionActive());
            }
            return super.update(sql, args);
        }
    }

    /** 统计提交次数的事务管理器：验证每批各自提交而非共用一个事务。 */
    private static class CountingTransactionManager extends DataSourceTransactionManager {
        int commits;

        CountingTransactionManager(javax.sql.DataSource dataSource) {
            super(dataSource);
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            commits++;
            super.doCommit(status);
        }
    }
}
