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
 * 定时按保留天数删除过期数据：执行类四表、审计两表与用量表按 create_time 截止删除，知识
 * 摄取任务只删已成功、失败或取消的终结行；单表删除失败只记 error 日志并继续其余表。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DataRetentionService {

    /**
     * 执行删除 SQL 的 JDBC 模板。
     */
    private final JdbcTemplate jdbcTemplate;
    /**
     * 四类数据的保留天数与启用开关。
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
