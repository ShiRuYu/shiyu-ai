package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.common.foundation.utils.Ids;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryToolApprovalRepository;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApprovalStatus;
import com.shiyu.ai.agent.implementation.runtime.port.ToolApprovalRepository;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * 高风险工具审批：创建 PENDING 审批（5 分钟过期），人工批准/拒绝后
 * 由执行管线认领消费；所有查询按租户与所有者隔离。
 */
@Service
public class ToolApprovalService {
    /** 审批记录仓储。 */
    private final ToolApprovalRepository approvals;

    /** 使用内存审批仓储创建服务（无持久化场景）。 */
    public ToolApprovalService() {
        this(new InMemoryToolApprovalRepository());
    }

    /**
     * 注入审批仓储。
     *
     * @param approvals 审批记录仓储实现
     */
    @Autowired
    public ToolApprovalService(ToolApprovalRepository approvals) {
        this.approvals = approvals;
    }

    /**
     * 为一次高风险工具调用创建 PENDING 审批，300 秒后过期。
     *
     * @param runId 所属 AI Run 标识
     * @param tenantId 租户标识，不可为空
     * @param ownerUserId 所有者用户标识
     * @param toolName 待审批的工具名
     * @param argumentsRedacted 脱敏后的参数文本（管线传入摘要与参数哈希信封）
     * @return 新建的待审批记录
     */
    public ToolApproval request(
            String runId,
            TenantId tenantId,
            long ownerUserId,
            String toolName,
            String argumentsRedacted) {
        TenantId tenant = requireTenant(tenantId);
        Instant now = Instant.now();
        ToolApproval value =
                new ToolApproval(
                        Ids.hyphenated(),
                        runId,
                        tenant.value(),
                        ownerUserId,
                        toolName,
                        argumentsRedacted,
                        ToolApprovalStatus.PENDING,
                        now,
                        null,
                        now.plusSeconds(300));
        approvals.insert(value);
        return value;
    }

    /**
     * 列出某 Run 下该所有者的审批记录。
     *
     * @param runId AI Run 标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 审批记录列表
     */
    public List<ToolApproval> list(String runId, TenantId tenantId, long ownerUserId) {
        TenantId tenant = requireTenant(tenantId);
        return approvals.list(runId, tenant, ownerUserId);
    }

    /**
     * 列出该所有者的全部审批记录（不限 Run）。
     *
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 审批记录列表
     */
    public List<ToolApproval> listAll(TenantId tenantId, long ownerUserId) {
        TenantId tenant = requireTenant(tenantId);
        return approvals.listAll(tenant, ownerUserId);
    }

    /**
     * 按租户与所有者校验查询审批记录，不存在时抛 IllegalArgumentException。
     *
     * @param id 审批记录标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 匹配的审批记录
     */
    public ToolApproval require(String id, TenantId tenantId, long ownerUserId) {
        TenantId tenant = requireTenant(tenantId);
        return approvals
                .find(id, tenant, ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("approval not found"));
    }

    /** 原子地为唯一匹配的工具调用占用审批记录。 */
    public ToolApproval claimForExecution(
            String id,
            TenantId tenantId,
            long ownerUserId,
            String runId,
            String toolName,
            String argumentsRedacted) {
        ToolApproval current = require(id, tenantId, ownerUserId);
        if (current.status() != ToolApprovalStatus.APPROVED
                || !Objects.equals(current.runId(), runId)
                || !Objects.equals(current.toolName(), toolName)
                || !Objects.equals(current.argumentsRedacted(), argumentsRedacted)) {
            throw new IllegalStateException("tool approval does not match this invocation");
        }
        ToolApproval claimed = new ToolApproval(
                current.id(), current.runId(), current.tenantId(), current.ownerUserId(),
                current.toolName(), current.argumentsRedacted(), ToolApprovalStatus.CLAIMED,
                current.createdAt(), current.decidedAt(), current.expiresAt());
        if (approvals.update(claimed, ToolApprovalStatus.APPROVED) != 1) {
            throw new IllegalStateException("tool approval has already been claimed");
        }
        return claimed;
    }

    /** 将已执行成功的占用审批记录推进到完成状态。 */
    public ToolApproval completeClaimed(String id, TenantId tenantId, long ownerUserId) {
        ToolApproval current = require(id, tenantId, ownerUserId);
        if (current.status() != ToolApprovalStatus.CLAIMED) {
            throw new IllegalStateException("tool approval is not claimed");
        }
        ToolApproval completed = new ToolApproval(
                current.id(), current.runId(), current.tenantId(), current.ownerUserId(),
                current.toolName(), current.argumentsRedacted(), ToolApprovalStatus.COMPLETED,
                current.createdAt(), current.decidedAt(), current.expiresAt());
        if (approvals.update(completed, ToolApprovalStatus.CLAIMED) != 1) {
            throw new IllegalStateException("tool approval completion could not be recorded");
        }
        return completed;
    }

    /** 将经人工确认没有产生外部副作用的认领审批收敛为未执行终态。 */
    public ToolApproval markClaimedNotExecuted(
            String id, TenantId tenantId, long ownerUserId) {
        ToolApproval current = require(id, tenantId, ownerUserId);
        if (current.status() != ToolApprovalStatus.CLAIMED) {
            throw new IllegalStateException("tool approval is not claimed");
        }
        ToolApproval resolved = new ToolApproval(
                current.id(), current.runId(), current.tenantId(), current.ownerUserId(),
                current.toolName(), current.argumentsRedacted(), ToolApprovalStatus.NOT_EXECUTED,
                current.createdAt(), Instant.now(), current.expiresAt());
        if (approvals.update(resolved, ToolApprovalStatus.CLAIMED) != 1) {
            throw new IllegalStateException("tool approval resolution could not be recorded");
        }
        return resolved;
    }

    /**
     * 人工裁决审批：已非 PENDING 时直接返回现状（重复裁决幂等）；
     * 裁决时已过期的记录置 EXPIRED 而非按裁决结果生效；
     * CAS 更新失败时返回并发下的最新记录。
     *
     * @param id 审批记录标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @param status 裁决结果，仅允许 APPROVED/REJECTED
     * @return 裁决后的审批记录
     */
    public ToolApproval decide(
            String id, TenantId tenantId, long ownerUserId, ToolApprovalStatus status) {
        TenantId tenant = requireTenant(tenantId);
        if (status != ToolApprovalStatus.APPROVED && status != ToolApprovalStatus.REJECTED) {
            throw new IllegalArgumentException("approval decision must be APPROVED or REJECTED");
        }
        ToolApproval current =
                approvals
                        .find(id, tenant, ownerUserId)
                        .orElseThrow(() -> new IllegalArgumentException("approval not found"));
        if (current.status() != ToolApprovalStatus.PENDING) return current;
        Instant now = Instant.now();
        ToolApprovalStatus nextStatus =
                now.isAfter(current.expiresAt()) ? ToolApprovalStatus.EXPIRED : status;
        ToolApproval next =
                new ToolApproval(
                        current.id(),
                        current.runId(),
                        current.tenantId(),
                        current.ownerUserId(),
                        current.toolName(),
                        current.argumentsRedacted(),
                        nextStatus,
                        current.createdAt(),
                        now,
                        current.expiresAt());
        if (approvals.update(next, ToolApprovalStatus.PENDING) != 1)
            return approvals.find(id, tenant, ownerUserId).orElseThrow();
        return next;
    }

    private static TenantId requireTenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        return tenantId;
    }
}
