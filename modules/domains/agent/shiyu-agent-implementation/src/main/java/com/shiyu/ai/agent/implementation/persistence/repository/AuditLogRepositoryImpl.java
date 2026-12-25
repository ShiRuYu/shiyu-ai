package com.shiyu.ai.agent.implementation.persistence.repository;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AuditLogDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.AuditLogMapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * observation_audit_log 表仓储，只写不读：insert 追加一条审计记录。
 * 写入前经 TenantScope.requireMatches 校验租户上下文一致，记录为 null 或 userId 非正数时抛 IllegalArgumentException，并强制以传入 tenantId 覆写后 insertSelective；
 * 带 eventId 的记录以唯一索引幂等，重投冲突跳过。
 */
@Slf4j
@Component
public class AuditLogRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository {

    /**
     * observation_audit_log 表 Mapper，审计行追加写入经此执行。
     */
    @Resource private AuditLogMapper auditLogMapper;

    public void insert(TenantId tenantId, AuditLogBO auditLog) {
        TenantScope.requireMatches(tenantId);
        if (auditLog == null) {
            throw new IllegalArgumentException("audit tenantId and record are required");
        }
        if (auditLog.getUserId() == null || auditLog.getUserId() <= 0) {
            throw new IllegalArgumentException("audit userId must be positive");
        }
        auditLog.setTenantId(tenantId.value());
        try {
            auditLogMapper.insertSelective(MapstructUtils.convert(auditLog, AuditLogDO.class));
        } catch (DuplicateKeyException duplicate) {
            // 唯一冲突只可能来自 event_id 幂等键：至少一次投递的重投，跳过即幂等成功。
            // 无 eventId 时不吞错，避免掩盖其他唯一约束问题。
            if (auditLog.getEventId() == null || auditLog.getEventId().isBlank()) {
                throw duplicate;
            }
            log.debug("审计事件重投跳过: eventId={}", auditLog.getEventId());
        }
    }
}
