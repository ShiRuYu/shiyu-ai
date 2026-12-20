package com.shiyu.ai.composition.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 验证数据保留清理：全部删除单事务、单表失败不中止其余、只删过期运维记录、不引用已退役的记忆表。
 */
class DataRetentionServiceTest {

    /**
     * cleanup() 必须是 public 才能让 @Transactional 生效：用 Spring 代理包一层后，
     * 全部删除都应在同一个活动事务里执行。未经过代理直接调用时则不在事务里——
     * 这个对照证明测试本身能分辨事务边界是否存在。
     */
    @Test
    void cleanupRunsAllDeletesInsideOneTransactionWhenProxied() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:retention_tx_"
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        RecordingJdbcTemplate jdbcTemplate = new RecordingJdbcTemplate(dataSource);
        createOperationalTables(jdbcTemplate);
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        for (String table :
                new String[] {
                    "agent_node_execution",
                    "agent_checkpoint",
                    "observation_execution_timeline",
                    "agent_execution",
                    "observation_audit_log",
                    "knowledge_audit_log",
                    "governance_usage_record"
                }) {
            insertTimestamped(jdbcTemplate, table, old);
        }
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(old),
                "SUCCEEDED");

        DataRetentionProperties properties = new DataRetentionProperties();
        properties.setEnabled(true);
        properties.setExecutionDays(1);
        properties.setAuditDays(1);
        properties.setUsageDays(1);
        properties.setTaskDays(1);

        DataRetentionService raw = new DataRetentionService(jdbcTemplate, properties);
        raw.cleanup();
        assertTrue(
                !jdbcTemplate.transactionActiveFlags.isEmpty()
                        && jdbcTemplate.transactionActiveFlags.stream().noneMatch(flag -> flag),
                () -> "direct call should run outside a transaction, flags="
                        + jdbcTemplate.transactionActiveFlags);

        for (String table :
                new String[] {
                    "agent_node_execution",
                    "agent_checkpoint",
                    "observation_execution_timeline",
                    "agent_execution",
                    "observation_audit_log",
                    "knowledge_audit_log",
                    "governance_usage_record"
                }) {
            insertTimestamped(jdbcTemplate, table, old);
        }
        jdbcTemplate.update(
                "INSERT INTO knowledge_ingestion_job (create_time, job_status) VALUES (?, ?)",
                Timestamp.from(old),
                "SUCCEEDED");
        jdbcTemplate.transactionActiveFlags.clear();

        DataRetentionService proxied = transactional(raw, dataSource);
        proxied.cleanup();

        assertEquals(8, jdbcTemplate.transactionActiveFlags.size());
        assertTrue(
                jdbcTemplate.transactionActiveFlags.stream().allMatch(flag -> flag),
                () -> "all deletes should run inside one transaction, flags="
                        + jdbcTemplate.transactionActiveFlags);
        assertEquals(0, count(jdbcTemplate, "agent_execution"));
        assertEquals(0, count(jdbcTemplate, "knowledge_ingestion_job"));
    }

    @Test
    void aFailingTableDoesNotAbortTheRemainingDeletes() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Timestamp.class)))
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

        new DataRetentionService(jdbcTemplate, properties).cleanup();

        // 单表失败被捕获并记 error 日志，不中断其余 7 张表的删除。
        verify(jdbcTemplate).update(contains("agent_node_execution"), any(Timestamp.class));
        verify(jdbcTemplate).update(contains("agent_execution"), any(Timestamp.class));
        verify(jdbcTemplate).update(contains("knowledge_ingestion_job"), any(Timestamp.class));
    }

    @Test
    void removesOnlyExpiredOperationalRecordsOnH2() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL(
                "jdbc:h2:mem:retention_"
                        + UUID.randomUUID().toString().replace("-", "")
                        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);

        createOperationalTables(jdbcTemplate);
        Instant old = Instant.now().minus(2, ChronoUnit.DAYS);
        Instant current = Instant.now();
        for (String table :
                new String[] {
                    "agent_node_execution",
                    "agent_checkpoint",
                    "observation_execution_timeline",
                    "agent_execution",
                    "observation_audit_log",
                    "knowledge_audit_log",
                    "governance_usage_record"
                }) {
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

        DataRetentionProperties properties = new DataRetentionProperties();
        properties.setEnabled(true);
        properties.setExecutionDays(1);
        properties.setAuditDays(1);
        properties.setUsageDays(1);
        properties.setTaskDays(1);

        new DataRetentionService(jdbcTemplate, properties).cleanup();

        for (String table :
                new String[] {
                    "agent_node_execution",
                    "agent_checkpoint",
                    "observation_execution_timeline",
                    "agent_execution",
                    "observation_audit_log",
                    "knowledge_audit_log",
                    "governance_usage_record"
                }) {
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
        when(jdbcTemplate.update(anyString(), any(Timestamp.class))).thenReturn(0);

        DataRetentionProperties properties = new DataRetentionProperties();
        properties.setEnabled(true);

        new DataRetentionService(jdbcTemplate, properties).cleanup();

        verify(jdbcTemplate, never())
                .update(contains("memory_episodic_memory"), any(Timestamp.class));
    }

    private void createOperationalTables(JdbcTemplate jdbcTemplate) {
        for (String table :
                new String[] {
                    "agent_node_execution",
                    "agent_checkpoint",
                    "observation_execution_timeline",
                    "agent_execution",
                    "observation_audit_log",
                    "knowledge_audit_log",
                    "governance_usage_record"
                }) {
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

    /** 与 Spring Boot 运行时的事务代理等价：给目标包一层 TransactionInterceptor。 */
    private static DataRetentionService transactional(
            DataRetentionService target, javax.sql.DataSource dataSource) {
        ProxyFactory proxy = new ProxyFactory(target);
        proxy.setProxyTargetClass(true);
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(new DataSourceTransactionManager(dataSource));
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxy.addAdvice(interceptor);
        return (DataRetentionService) proxy.getProxy();
    }

    /** 记录每次 update 调用时是否处于活动事务中的 JdbcTemplate。 */
    private static class RecordingJdbcTemplate extends JdbcTemplate {
        final List<Boolean> transactionActiveFlags = new ArrayList<>();

        RecordingJdbcTemplate(javax.sql.DataSource dataSource) {
            super(dataSource);
        }

        @Override
        public int update(String sql, Object... args) throws DataAccessException {
            transactionActiveFlags.add(
                    TransactionSynchronizationManager.isActualTransactionActive());
            return super.update(sql, args);
        }
    }
}
