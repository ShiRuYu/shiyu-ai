package com.shiyu.ai.composition.retention;

import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 定时按保留天数删除过期数据：执行类四表、审计两表与用量表按 create_time 截止删除，知识
 * 摄取任务只删已成功、失败或取消的终结行。
 *
 * <p>每张表分批删除、每批一个独立事务：批间提交释放连接与行锁，单批失败只回滚该批；
 * 单表失败不中止其余表，但全部表尝试完后汇总上抛，失败不静默（旧实现 8 表共用一个
 * 事务且 catch 后继续，PostgreSQL 下事务 aborted 后整批在 commit 时静默回滚）。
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
     * 四类数据的保留天数、启用开关与分批参数。
     */
    private final DataRetentionProperties properties;
    /**
     * 编程式事务执行器：每批删除一个独立事务（本类方法本身不在事务内）。
     */
    private final TransactionTemplateExecutor transactions;

    /**
     * 清理一轮过期数据。故意不加 {@code @Transactional}：8 张表不能共用一个事务，
     * 每批删除经 {@link #transactions} 各自开事务提交；调用方也不得把本方法包进外层
     * 事务，否则各批会参与外层事务、独立性失效（且 H2 单连接下无法用 REQUIRES_NEW 绕开）。
     *
     * @throws IllegalStateException 任一表删除失败时，在其余表都尝试完后汇总上抛，
     *     各表原始异常挂在 suppressed 上；已成功提交的批次不受影响
     */
    @Scheduled(
            fixedDelayString = "${shiyu.retention.data.interval-ms:3600000}",
            initialDelayString = "${shiyu.retention.data.initial-delay-ms:180000}")
    public void cleanup() {
        if (!properties.isEnabled()) return;
        Instant now = Instant.now();
        Instant executionCutoff =
                now.minus(Math.max(1, properties.getExecutionDays()), ChronoUnit.DAYS);
        Instant auditCutoff = now.minus(Math.max(1, properties.getAuditDays()), ChronoUnit.DAYS);
        Instant usageCutoff = now.minus(Math.max(1, properties.getUsageDays()), ChronoUnit.DAYS);
        Instant taskCutoff = now.minus(Math.max(1, properties.getTaskDays()), ChronoUnit.DAYS);

        List<String> failedTables = new ArrayList<>();
        List<DataAccessException> failures = new ArrayList<>();
        deleteInBatches("agent_node_execution", "create_time < ?", executionCutoff,
                failedTables, failures);
        deleteInBatches("agent_checkpoint", "create_time < ?", executionCutoff,
                failedTables, failures);
        deleteInBatches("observation_execution_timeline", "create_time < ?", executionCutoff,
                failedTables, failures);
        deleteInBatches("agent_execution", "create_time < ?", executionCutoff,
                failedTables, failures);
        deleteInBatches("observation_audit_log", "create_time < ?", auditCutoff,
                failedTables, failures);
        deleteInBatches("knowledge_audit_log", "create_time < ?", auditCutoff,
                failedTables, failures);
        deleteInBatches("governance_usage_record", "create_time < ?", usageCutoff,
                failedTables, failures);
        deleteInBatches(
                "knowledge_ingestion_job",
                "create_time < ? AND job_status IN ('SUCCEEDED', 'FAILED', 'CANCELLED')",
                taskCutoff,
                failedTables,
                failures);

        if (!failures.isEmpty()) {
            IllegalStateException aggregated =
                    new IllegalStateException(
                            "Retention cleanup failed for tables " + failedTables);
            failures.forEach(aggregated::addSuppressed);
            throw aggregated;
        }
    }

    /**
     * 分批删除一张表的过期行：每批在独立事务里按 id 子查询限量删除（PostgreSQL 的
     * DELETE 不支持 LIMIT，H2/PG 都支持子查询形式；8 张表都有 id 主键），删满一批
     * 就继续下一批，直到删不满一批或达到单轮批数上限。失败只记入汇总，不中止其余表；
     * 本表已提交的批次保留，剩余行下一轮再删。
     */
    private void deleteInBatches(
            String table,
            String expiryCondition,
            Instant cutoff,
            List<String> failedTables,
            List<DataAccessException> failures) {
        String sql =
                "DELETE FROM "
                        + table
                        + " WHERE id IN (SELECT id FROM "
                        + table
                        + " WHERE "
                        + expiryCondition
                        + " LIMIT ?)";
        int batchSize = Math.max(1, properties.getBatchSize());
        int maxBatches = Math.max(1, properties.getMaxBatchesPerTable());
        long totalDeleted = 0;
        try {
            for (int batch = 0; batch < maxBatches; batch++) {
                int deleted =
                        transactions.executeNew(
                                () -> jdbcTemplate.update(sql, Timestamp.from(cutoff), batchSize));
                totalDeleted += deleted;
                if (deleted < batchSize) break;
                if (batch == maxBatches - 1) {
                    log.warn(
                            "Retention cleanup hit batch cap for {} ({} batches x {} rows);"
                                    + " remaining expired rows wait for next run",
                            table,
                            maxBatches,
                            batchSize);
                }
            }
        } catch (DataAccessException exception) {
            log.error(
                    "Retention cleanup failed for table {} after deleting {} rows",
                    table,
                    totalDeleted,
                    exception);
            failedTables.add(table);
            failures.add(exception);
            return;
        }
        if (totalDeleted > 0) {
            log.info("Retention cleanup deleted {} rows from {}", totalDeleted, table);
        }
    }
}
