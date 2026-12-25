package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.kernel.context.TenantId;

/**
 * 审计日志的写入端口：只追加，不提供查询与删除。
 */
public interface AuditLogRepository {
    /**
     * 追加一条审计日志；租户须与当前上下文一致，用户标识须为正数。
     * 记录带 eventId 时以唯一索引幂等：重投冲突跳过，不抛错、不重复落库。
     *
     * @param tenantId 日志所属租户，以此参数为准
     * @param auditLog 待写入的审计记录
     */
    void insert(TenantId tenantId, AuditLogBO auditLog);
}
