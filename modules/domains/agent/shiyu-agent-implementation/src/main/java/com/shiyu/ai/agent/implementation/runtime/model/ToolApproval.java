package com.shiyu.ai.agent.implementation.runtime.model;

import com.shiyu.ai.agent.contract.runtime.*;

import java.time.Instant;

/**
 * 高风险工具调用的审批单：工具执行前先落单等待人工批准，参数只存脱敏版本，
 * 批准后凭哈希信封保证批准内容与执行内容一致；超时未决自动过期。
 *
 * @param id 审批单标识，非空
 * @param runId 所属运行标识，非空
 * @param tenantId 所属租户，必须为正
 * @param ownerUserId 发起用户，必须为正
 * @param toolName 待执行工具名，非空
 * @param argumentsRedacted 脱敏后的工具参数 JSON，为 null 时归一为 "{}"
 * @param status 审批状态，为 null 时归一为 PENDING
 * @param createdAt 创建时间，为 null 时取当前时刻
 * @param decidedAt 审批决定时间，未决为 null
 * @param expiresAt 过期时间，为 null 时取创建时间后 300 秒，不得早于创建时间
 */
public record ToolApproval(
        String id,
        String runId,
        long tenantId,
        long ownerUserId,
        String toolName,
        String argumentsRedacted,
        ToolApprovalStatus status,
        Instant createdAt,
        Instant decidedAt,
        Instant expiresAt) {
    public ToolApproval(
            String id,
            String runId,
            long tenantId,
            long ownerUserId,
            String toolName,
            String argumentsRedacted,
            ToolApprovalStatus status,
            Instant createdAt,
            Instant decidedAt) {
        this(
                id,
                runId,
                tenantId,
                ownerUserId,
                toolName,
                argumentsRedacted,
                status,
                createdAt,
                decidedAt,
                (createdAt == null ? Instant.now() : createdAt).plusSeconds(300));
    }

    public ToolApproval {
        if (id == null
                || id.isBlank()
                || runId == null
                || runId.isBlank()
                || tenantId <= 0
                || ownerUserId <= 0
                || toolName == null
                || toolName.isBlank())
            throw new IllegalArgumentException("approval identity is required");
        argumentsRedacted = argumentsRedacted == null ? "{}" : argumentsRedacted;
        status = status == null ? ToolApprovalStatus.PENDING : status;
        createdAt = createdAt == null ? Instant.now() : createdAt;
        expiresAt = expiresAt == null ? createdAt.plusSeconds(300) : expiresAt;
        if (expiresAt.isBefore(createdAt))
            throw new IllegalArgumentException("approval expiry cannot precede creation");
    }
}
