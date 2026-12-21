package com.shiyu.ai.memory.implementation.domain.magma.port;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.model.*;

/**
 * 记忆治理端口：对已入库事件做确认、撤销与取代。操作前都按访问策略校验
 * 请求方对该事件可读；事件不存在或无权读取时抛 IllegalArgumentException。
 */
public interface MemoryGovernancePort {
    /**
     * 确认事件生效：仅 CANDIDATE 转 ACTIVE 并在提交后刷新语义索引，确认后才参与检索。
     * 原已 ACTIVE 时幂等、不重写索引；终态 SUPERSEDED/REVOKED 抛 IllegalStateException，
     * 不可复活；索引更新失败只记日志，不影响状态变更。
     *
     * @param tenantId 事件所属租户
     * @param eventId 待确认事件标识
     * @param requesterSubjectType 请求方主体类型；Web 层只用用户标识认请求方时可传 null（不限类型）
     * @param requesterSubjectId 请求方主体标识
     */
    void confirm(TenantId tenantId, String eventId, String requesterSubjectType, String requesterSubjectId);

    /**
     * 撤销事件：CANDIDATE/ACTIVE 转 REVOKED（REVOKED 幂等，SUPERSEDED 终态拒绝），
     * 状态与边停用同一事务，提交后从语义索引删除，撤销后不再参与检索，事件行保留。
     * 索引删除失败只记日志，不影响状态变更。
     *
     * @param tenantId 事件所属租户
     * @param eventId 待撤销事件标识
     * @param requesterSubjectType 请求方主体类型；Web 层只用用户标识认请求方时可传 null（不限类型）
     * @param requesterSubjectId 请求方主体标识
     */
    void revoke(TenantId tenantId, String eventId, String requesterSubjectType, String requesterSubjectId);

    /**
     * 用新事件取代旧事件：仅 CANDIDATE/ACTIVE 旧事件可转 SUPERSEDED（终态拒绝），
     * 停用其关系边、提交后删语义索引，新事件按正常写入流程入库，整体同一事务。
     * 请求方须对旧事件可读。
     *
     * @param tenantId 事件所属租户
     * @param oldEventId 被取代的旧事件标识
     * @param replacement 新事件的写入命令
     * @param requesterSubjectType 请求方主体类型；Web 层只用用户标识认请求方时可传 null（不限类型）
     * @param requesterSubjectId 请求方主体标识
     * @return 新入库的事件
     */
    MemoryEvent supersede(
            TenantId tenantId,
            String oldEventId,
            IngestMemoryCommand replacement,
            String requesterSubjectType,
            String requesterSubjectId);
}
