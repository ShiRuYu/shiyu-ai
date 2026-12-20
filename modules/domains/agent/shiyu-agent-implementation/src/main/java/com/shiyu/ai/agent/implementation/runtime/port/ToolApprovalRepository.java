package com.shiyu.ai.agent.implementation.runtime.port;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApprovalStatus;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Optional;
import java.time.Instant;

/**
 * 高风险工具审批的仓储端口：查询按租户与属主隔离，状态变更以期望状态做 CAS
 * 防止并发重复决策，另含超时审批的批量过期与过期补偿租约。
 */
public interface ToolApprovalRepository {
    /**
     * 新增一条工具审批；审批标识已存在时失败，不覆盖已有审批。
     *
     * @param approval 待保存的审批快照，含运行标识、工具名、脱敏参数与过期时间
     */
    void insert(ToolApproval approval);

    /**
     * 列出某次运行的全部工具审批，按创建时间、标识升序。
     *
     * @param runId 审批所属运行标识
     * @param tenantId 审批所属租户
     * @param ownerUserId 审批属主用户标识
     * @return 审批列表，无匹配时为空列表
     */
    List<ToolApproval> list(String runId, TenantId tenantId, long ownerUserId);

    /**
     * 列出某属主的全部工具审批（不限运行），按创建时间倒序、标识升序。
     *
     * @param tenantId 审批所属租户
     * @param ownerUserId 审批属主用户标识
     * @return 审批列表，无匹配时为空列表
     */
    List<ToolApproval> listAll(TenantId tenantId, long ownerUserId);

    /**
     * 按标识查审批，并校验租户与属主都匹配，防止跨属主读取。
     *
     * @param id 审批标识
     * @param tenantId 审批所属租户
     * @param ownerUserId 审批属主用户标识
     * @return 命中的审批；不存在或租户、属主不符时为 empty
     */
    Optional<ToolApproval> find(String id, TenantId tenantId, long ownerUserId);

    /**
     * CAS 更新审批状态与决策时间：仅当存量状态等于期望状态时才生效，
     * 防止两人同时批准或拒绝同一条审批。
     *
     * @param approval 含新状态与决策时间的审批快照，按其标识、租户与属主定位
     * @param expectedStatus 更新前存量应处于的状态
     * @return 1 表示已更新；0 表示审批不存在或状态已被他人改变
     */
    int update(ToolApproval approval, ToolApprovalStatus expectedStatus);

    /**
     * 把该属主已超过过期时间的待决定审批批量置为已过期，并写入决策时间。
     *
     * @param tenantId 审批所属租户
     * @param ownerUserId 审批属主用户标识
     * @return 本次置为过期的条数
     */
    int expirePending(TenantId tenantId, long ownerUserId);

    /** 查询已逾期待决定或仍需完成过期补偿的审批。 */
    List<ToolApproval> findExpiryCompensationWork(Instant now, int limit);

    /** 兼容旧调用方的过期审批扫描方法。 */
    default List<ToolApproval> findOverdueRunning(Instant now, int limit) {
        return findExpiryCompensationWork(now, limit);
    }

    /** 使用审批当前状态及决定时间执行 CAS，租用过期补偿工作。 */
    int claimExpiryCompensation(ToolApproval candidate, Instant now, Instant leaseUntil);

    /** 仅允许当前租约持有者完成补偿。 */
    int completeExpiryCompensation(
            String id,
            TenantId tenantId,
            long ownerUserId,
            Instant leaseUntil,
            Instant completedAt);
}
