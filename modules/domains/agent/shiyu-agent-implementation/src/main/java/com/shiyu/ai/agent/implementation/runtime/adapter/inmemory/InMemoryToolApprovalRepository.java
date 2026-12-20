package com.shiyu.ai.agent.implementation.runtime.adapter.inmemory;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApprovalStatus;
import com.shiyu.ai.agent.implementation.runtime.port.ToolApprovalRepository;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 工具审批的内存仓储（ConcurrentHashMap，按审批 id 索引），数据不落盘。查询按租户与属主
 * 过滤，状态更新以期望状态做 CAS 防并发重复决策，过期扫描把超时的 PENDING 置为 EXPIRED。
 */
public class InMemoryToolApprovalRepository implements ToolApprovalRepository {
    private final Map<String, ToolApproval> values = new ConcurrentHashMap<>();

    /**
     * 以审批 id 为键存入审批；id 已存在时抛 IllegalStateException，不覆盖。
     *
     * @param approval 待存入的审批快照
     */
    @Override
    public void insert(ToolApproval approval) {
        if (values.putIfAbsent(approval.id(), approval) != null)
            throw new IllegalStateException("approval already exists");
    }

    /**
     * 列出某次运行的全部工具审批，按创建时间、id 升序。
     *
     * @param runId 运行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 审批列表，无匹配时为空列表
     */
    @Override
    public List<ToolApproval> list(String runId, TenantId tenantId, long ownerUserId) {
        long value = tenant(tenantId);
        return values.values().stream()
                .filter(
                        a ->
                                a.runId().equals(runId)
                                        && a.tenantId() == value
                                        && a.ownerUserId() == ownerUserId)
                .sorted(
                        java.util.Comparator.comparing(ToolApproval::createdAt)
                                .thenComparing(ToolApproval::id))
                .toList();
    }

    /**
     * 列出某属主的全部工具审批（不限运行），按创建时间倒序、id 升序。
     *
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 审批列表，无匹配时为空列表
     */
    @Override
    public List<ToolApproval> listAll(TenantId tenantId, long ownerUserId) {
        long value = tenant(tenantId);
        return values.values().stream()
                .filter(a -> a.tenantId() == value && a.ownerUserId() == ownerUserId)
                .sorted(
                        java.util.Comparator.comparing(ToolApproval::createdAt)
                                .reversed()
                                .thenComparing(ToolApproval::id))
                .toList();
    }

    /**
     * 按审批 id 查审批，并校验租户与属主匹配。
     *
     * @param id 审批 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 命中的审批；不存在或租户、属主不符时为 empty
     */
    @Override
    public Optional<ToolApproval> find(String id, TenantId tenantId, long ownerUserId) {
        long value = tenant(tenantId);
        return Optional.ofNullable(values.get(id))
                .filter(a -> a.tenantId() == value && a.ownerUserId() == ownerUserId);
    }

    /**
     * CAS 更新审批：按 id 定位，仅当存量状态等于 expectedStatus 时整体替换为 approval，
     * 防止并发重复决策。
     *
     * @param approval 含新状态与决策时间的审批快照
     * @param expectedStatus 替换前应匹配的存量状态
     * @return 1 表示已替换；0 表示审批不存在或状态不符
     */
    @Override
    public int update(ToolApproval approval, ToolApprovalStatus expectedStatus) {
        ToolApproval[] replaced = {null};
        values.computeIfPresent(
                approval.id(),
                (id, current) -> {
                    if (current.status() != expectedStatus) return current;
                    replaced[0] = approval;
                    return approval;
                });
        return replaced[0] == approval ? 1 : 0;
    }

    /**
     * 扫描全部审批，把该租户与属主下已超过过期时间的 PENDING 置为 EXPIRED 并写入决策时间。
     *
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 本次置为过期的条数
     */
    @Override
    public int expirePending(TenantId tenantId, long ownerUserId) {
        long value = tenant(tenantId);
        int[] count = {0};
        values.replaceAll(
                (id, current) -> {
                    if (current.tenantId() == value
                            && current.ownerUserId() == ownerUserId
                            && current.status() == ToolApprovalStatus.PENDING
                            && Instant.now().isAfter(current.expiresAt())) {
                        count[0]++;
                        return new ToolApproval(
                                current.id(),
                                current.runId(),
                                current.tenantId(),
                                current.ownerUserId(),
                                current.toolName(),
                                current.argumentsRedacted(),
                                ToolApprovalStatus.EXPIRED,
                                current.createdAt(),
                                Instant.now(),
                                current.expiresAt());
                    }
                    return current;
                });
        return count[0];
    }

    @Override
    public List<ToolApproval> findExpiryCompensationWork(Instant now, int limit) {
        return values.values().stream()
                .filter(value -> (value.status() == ToolApprovalStatus.PENDING
                                && value.expiresAt().isBefore(now))
                        || value.status() == ToolApprovalStatus.EXPIRED
                        || (value.status() == ToolApprovalStatus.COMPENSATING
                                && value.decidedAt() != null
                                && !value.decidedAt().isAfter(now)))
                .sorted(java.util.Comparator.comparing(ToolApproval::expiresAt)
                        .thenComparing(ToolApproval::id))
                .limit(Math.max(1, Math.min(limit, 100)))
                .toList();
    }

    @Override
    public int claimExpiryCompensation(
            ToolApproval candidate, Instant now, Instant leaseUntil) {
        ToolApproval[] claimed = {null};
        values.computeIfPresent(candidate.id(), (id, current) -> {
            boolean eligible = current.status() == ToolApprovalStatus.EXPIRED
                    || current.status() == ToolApprovalStatus.PENDING
                            && current.expiresAt().isBefore(now)
                    || current.status() == ToolApprovalStatus.COMPENSATING
                            && current.decidedAt() != null
                            && !current.decidedAt().isAfter(now);
            if (!eligible || current.status() != candidate.status()
                    || !java.util.Objects.equals(current.decidedAt(), candidate.decidedAt())
                    || current.tenantId() != candidate.tenantId()
                    || current.ownerUserId() != candidate.ownerUserId()) return current;
            claimed[0] = new ToolApproval(
                    current.id(), current.runId(), current.tenantId(), current.ownerUserId(),
                    current.toolName(), current.argumentsRedacted(),
                    ToolApprovalStatus.COMPENSATING, current.createdAt(), leaseUntil,
                    current.expiresAt());
            return claimed[0];
        });
        return claimed[0] == null ? 0 : 1;
    }

    @Override
    public int completeExpiryCompensation(
            String id, TenantId tenantId, long ownerUserId,
            Instant leaseUntil, Instant completedAt) {
        long value = tenant(tenantId);
        ToolApproval[] completed = {null};
        values.computeIfPresent(id, (key, current) -> {
            if (current.tenantId() != value || current.ownerUserId() != ownerUserId
                    || current.status() != ToolApprovalStatus.COMPENSATING
                    || !java.util.Objects.equals(current.decidedAt(), leaseUntil)) return current;
            completed[0] = new ToolApproval(
                    current.id(), current.runId(), current.tenantId(), current.ownerUserId(),
                    current.toolName(), current.argumentsRedacted(),
                    ToolApprovalStatus.COMPENSATED, current.createdAt(), completedAt,
                    current.expiresAt());
            return completed[0];
        });
        return completed[0] == null ? 0 : 1;
    }

    private static long tenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        return tenantId.value();
    }
}
