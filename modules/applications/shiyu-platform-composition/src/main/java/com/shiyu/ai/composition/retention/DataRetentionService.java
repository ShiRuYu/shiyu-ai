package com.shiyu.ai.composition.retention;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 提供 Data Retention 的查询、创建、更新及调用服务，协调业务变更和领域协作。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataRetentionService {

    /**
     * JDBC模板，表示当前对象中的对应属性。
     */
    private final JdbcTemplate jdbcTemplate;
    /**
     * 配置属性，表示当前对象中的对应属性。
     */
    private final DataRetentionProperties properties;

    /**
     * 必须是 public：{@code @Transactional} 只对代理可拦截的 public 方法生效，包级可见方法上的注解
     * 会被 Spring 代理静默忽略（此前 8 张表的删除各跑各的自动提交事务）。定时调度经代理调用本方法，
     * public 后 8 张表删除共享同一个事务。
     */
    @Scheduled(
            fixedDelayString = "${shiyu.retention.data.interval-ms:3600000}",
            initialDelayString = "${shiyu.retention.data.initial-delay-ms:180000}")
    @Transactional
    public void cleanup() {
        if (!properties.isEnabled()) return;
        Instant now = Instant.now();
        Instant executionCutoff =
                now.minus(Math.max(1, properties.getExecutionDays()), ChronoUnit.DAYS);
        Instant auditCutoff = now.minus(Math.max(1, properties.getAuditDays()), ChronoUnit.DAYS);
        Instant usageCutoff = now.minus(Math.max(1, properties.getUsageDays()), ChronoUnit.DAYS);
        Instant taskCutoff = now.minus(Math.max(1, properties.getTaskDays()), ChronoUnit.DAYS);
        deleteBefore("agent_node_execution", "create_time", executionCutoff);
        deleteBefore("agent_checkpoint", "create_time", executionCutoff);
        deleteBefore("observation_execution_timeline", "create_time", executionCutoff);
        deleteBefore("agent_execution", "create_time", executionCutoff);
        deleteBefore("observation_audit_log", "create_time", auditCutoff);
        deleteBefore("knowledge_audit_log", "create_time", auditCutoff);
        deleteBefore("governance_usage_record", "create_time", usageCutoff);
        deleteCompletedTasks(taskCutoff);
    }

    private void deleteCompletedTasks(Instant cutoff) {
        execute(
                "knowledge_ingestion_job",
                "DELETE FROM knowledge_ingestion_job WHERE create_time < ? AND job_status IN"
                        + " ('SUCCEEDED', 'FAILED', 'CANCELLED')",
                cutoff);
    }

    private void deleteBefore(String table, String timeColumn, Instant cutoff) {
        execute(table, "DELETE FROM " + table + " WHERE " + timeColumn + " < ?", cutoff);
    }

    private void execute(String table, String sql, Instant cutoff) {
        try {
            int deleted = jdbcTemplate.update(sql, Timestamp.from(cutoff));
            if (deleted > 0) log.info("Retention cleanup deleted {} rows from {}", deleted, table);
        } catch (DataAccessException exception) {
            log.error("Retention cleanup failed for table {}", table, exception);
        }
    }
}
