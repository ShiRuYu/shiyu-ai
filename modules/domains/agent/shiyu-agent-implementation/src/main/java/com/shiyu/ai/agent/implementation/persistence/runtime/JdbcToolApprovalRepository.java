package com.shiyu.ai.agent.implementation.persistence.runtime;

import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;
import com.shiyu.ai.agent.implementation.runtime.port.ToolApprovalRepository;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApprovalStatus;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 工具审批的 JDBC 仓储。审批按租户与属主隔离，写入与状态变更前校验当前 TenantScope；
 * 状态流转以期望状态做 CAS 防并发重复决策，过期扫描把超时的 PENDING 置为 EXPIRED。
 */
@Repository
public class JdbcToolApprovalRepository implements ToolApprovalRepository {
    /**
     * 访问 AI_TOOL_APPROVAL 表的 JdbcTemplate。
     */
    private final JdbcTemplate jdbc;

    /**
     * 注入访问工具审批表的 JdbcTemplate。
     *
     * @param jdbc 访问 AI_TOOL_APPROVAL 表的 JdbcTemplate
     */
    public JdbcToolApprovalRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 将新审批写入 AI_TOOL_APPROVAL 一行，保存脱敏后的工具参数、状态与创建/决策/过期时间；
     * decidedAt 为空时写 NULL。租户须与当前 TenantScope 一致。
     *
     * @param approval 待插入的审批快照，含运行 id、租户、属主与工具名
     */
    @Override
    public void insert(ToolApproval approval) {
        TenantScope.requireMatches(new TenantId(approval.tenantId()));
        jdbc.update(
                "INSERT INTO AI_TOOL_APPROVAL"
                    + " (ID,RUN_ID,TENANT_ID,OWNER_USER_ID,TOOL_NAME,ARGUMENTS_REDACTED,STATUS,CREATED_AT,DECIDED_AT,EXPIRES_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                approval.id(),
                approval.runId(),
                approval.tenantId(),
                approval.ownerUserId(),
                approval.toolName(),
                approval.argumentsRedacted(),
                approval.status().name(),
                Timestamp.from(approval.createdAt()),
                approval.decidedAt() == null ? null : Timestamp.from(approval.decidedAt()),
                Timestamp.from(approval.expiresAt()));
    }

    /**
     * 列出某次运行的全部工具审批，按创建时间、id 升序。
     *
     * @param runId 运行 id
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @return 审批列表，无匹配时为空列表
     */
    @Override
    public List<ToolApproval> list(String runId, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc.query(
                "SELECT * FROM AI_TOOL_APPROVAL WHERE RUN_ID=? AND TENANT_ID=? AND OWNER_USER_ID=?"
                        + " ORDER BY CREATED_AT,ID",
                (rs, n) -> map(rs),
                runId,
                tenantId.value(),
                ownerUserId);
    }

    /**
     * 列出某属主的全部工具审批（不限运行），按创建时间倒序、id 升序。
     *
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @return 审批列表，无匹配时为空列表
     */
    @Override
    public List<ToolApproval> listAll(TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc.query(
                "SELECT * FROM AI_TOOL_APPROVAL WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY"
                        + " CREATED_AT DESC,ID",
                (rs, n) -> map(rs),
                tenantId.value(),
                ownerUserId);
    }

    /**
     * 按审批 id、租户与属主查单条审批。
     *
     * @param id 审批 id
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @return 命中的审批；不存在或不属于该属主时为 empty
     */
    @Override
    public Optional<ToolApproval> find(String id, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM AI_TOOL_APPROVAL WHERE ID=? AND TENANT_ID=? AND"
                                + " OWNER_USER_ID=?",
                        (rs, n) -> map(rs),
                        id,
                        tenantId.value(),
                        ownerUserId)
                .stream()
                .findFirst();
    }

    /**
     * CAS 更新审批状态与决策时间：仅当库中状态等于 expectedStatus 时生效，防止并发重复决策。
     *
     * @param approval 含新状态与决策时间的审批快照
     * @param expectedStatus 更新前应匹配的库中状态
     * @return 1 表示已更新；0 表示状态已被他人改变或审批不存在
     */
    @Override
    public int update(ToolApproval approval, ToolApprovalStatus expectedStatus) {
        TenantScope.requireMatches(new TenantId(approval.tenantId()));
        return jdbc.update(
                "UPDATE AI_TOOL_APPROVAL SET STATUS=?,DECIDED_AT=? WHERE ID=? AND TENANT_ID=? AND"
                        + " OWNER_USER_ID=? AND STATUS=?",
                approval.status().name(),
                approval.decidedAt() == null ? null : Timestamp.from(approval.decidedAt()),
                approval.id(),
                approval.tenantId(),
                approval.ownerUserId(),
                expectedStatus.name());
    }

    /**
     * 把该属主已超过过期时间的 PENDING 审批批量置为 EXPIRED，决策时间写当前时间。
     *
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @return 本次置为过期的条数
     */
    @Override
    public int expirePending(TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc.update(
                "UPDATE AI_TOOL_APPROVAL SET STATUS='EXPIRED',DECIDED_AT=CURRENT_TIMESTAMP WHERE"
                        + " TENANT_ID=? AND OWNER_USER_ID=? AND STATUS='PENDING' AND"
                        + " EXPIRES_AT<CURRENT_TIMESTAMP",
                tenantId.value(),
                ownerUserId);
    }

    @Override
    public List<ToolApproval> findExpiryCompensationWork(Instant now, int limit) {
        return jdbc.query(
                "SELECT a.* FROM AI_TOOL_APPROVAL a WHERE"
                        + " ((a.STATUS='PENDING' AND a.EXPIRES_AT<?)"
                        + " OR a.STATUS='EXPIRED'"
                        + " OR (a.STATUS='COMPENSATING' AND a.DECIDED_AT<=?))"
                        + " AND EXISTS (SELECT 1 FROM AI_RUN r WHERE r.ID=a.RUN_ID"
                        + " AND r.TENANT_ID=a.TENANT_ID AND r.OWNER_USER_ID=a.OWNER_USER_ID)"
                        + " ORDER BY a.EXPIRES_AT,a.ID LIMIT ?",
                (rs, row) -> map(rs), Timestamp.from(now), Timestamp.from(now),
                Math.max(1, Math.min(limit, 100)));
    }

    @Override
    public int claimExpiryCompensation(
            ToolApproval candidate, Instant now, Instant leaseUntil) {
        TenantScope.requireMatches(new TenantId(candidate.tenantId()));
        String decisionTimestampCas = candidate.decidedAt() == null
                ? " AND DECIDED_AT IS NULL"
                : " AND DECIDED_AT=?";
        String sql = "UPDATE AI_TOOL_APPROVAL SET STATUS='COMPENSATING',DECIDED_AT=?"
                + " WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?"
                + " AND STATUS=? AND ((STATUS='EXPIRED')"
                + " OR (STATUS='PENDING' AND EXPIRES_AT<?)"
                + " OR (STATUS='COMPENSATING' AND DECIDED_AT<=?))"
                + decisionTimestampCas;
        if (candidate.decidedAt() == null) {
            return jdbc.update(
                    sql,
                    Timestamp.from(leaseUntil), candidate.id(), candidate.tenantId(),
                    candidate.ownerUserId(), candidate.status().name(), Timestamp.from(now),
                    Timestamp.from(now));
        }
        return jdbc.update(
                sql,
                Timestamp.from(leaseUntil), candidate.id(), candidate.tenantId(),
                candidate.ownerUserId(), candidate.status().name(), Timestamp.from(now),
                Timestamp.from(now), Timestamp.from(candidate.decidedAt()));
    }

    @Override
    public int completeExpiryCompensation(
            String id, TenantId tenantId, long ownerUserId,
            Instant leaseUntil, Instant completedAt) {
        TenantScope.requireMatches(tenantId);
        return jdbc.update(
                "UPDATE AI_TOOL_APPROVAL SET STATUS='COMPENSATED',DECIDED_AT=?"
                        + " WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?"
                        + " AND STATUS='COMPENSATING' AND DECIDED_AT=?",
                Timestamp.from(completedAt), id, tenantId.value(), ownerUserId,
                Timestamp.from(leaseUntil));
    }

    private ToolApproval map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ToolApproval(
                rs.getString("ID"),
                rs.getString("RUN_ID"),
                rs.getLong("TENANT_ID"),
                rs.getLong("OWNER_USER_ID"),
                rs.getString("TOOL_NAME"),
                rs.getString("ARGUMENTS_REDACTED"),
                ToolApprovalStatus.valueOf(rs.getString("STATUS")),
                rs.getTimestamp("CREATED_AT").toInstant(),
                rs.getTimestamp("DECIDED_AT") == null
                        ? null
                        : rs.getTimestamp("DECIDED_AT").toInstant(),
                rs.getTimestamp("EXPIRES_AT") == null
                        ? null
                        : rs.getTimestamp("EXPIRES_AT").toInstant());
    }
}
