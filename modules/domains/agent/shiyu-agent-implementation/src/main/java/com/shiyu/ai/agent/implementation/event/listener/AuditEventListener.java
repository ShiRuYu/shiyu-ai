package com.shiyu.ai.agent.implementation.event.listener;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 异步把 {@code AuditEvent} 转成审计日志记录并落库：写入在事件所属租户的作用域内执行，
 * 创建时间取落库时刻。租户为空或写入失败时只告警不抛异常，审计失败不阻断业务。
 */
@Slf4j
@Component
public class AuditEventListener {

    /** 审计日志仓储，负责把记录插入审计表。 */
    private final AuditLogRepository auditLogRepository;

    /**
     * 创建监听器。
     *
     * @param auditLogRepository 审计日志仓储
     */
    public AuditEventListener(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    /**
     * 收到审计事件后组装审计记录并在事件租户作用域内插入；任何失败只记录 warn 日志。
     *
     * @param event 审计事件，含租户、用户、动作、目标、结果与耗时；租户不得为空
     */
    @Async
    @EventListener
    public void onAuditEvent(AuditEvent event) {
        Objects.requireNonNull(event, "audit event must not be null");
        try {
            AuditLogBO record = new AuditLogBO();
            if (event.getTenantId() == null) {
                throw new IllegalArgumentException("audit event tenantId must not be null");
            }
            record.setTenantId(event.getTenantId().value());
            record.setUserId(event.getUserId());
            record.setAction(event.getAction());
            record.setTargetType(event.getTargetType());
            record.setTargetId(event.getTargetId());
            record.setDetail(event.getDetail());
            record.setIp(event.getIp());
            record.setResult(event.getResult());
            record.setErrorMsg(event.getErrorMsg());
            record.setDurationMs(event.getDurationMs());
            record.setCreateTime(LocalDateTime.now());
            TenantScope.withTenant(
                    event.getTenantId(),
                    () -> {
                        auditLogRepository.insert(event.getTenantId(), record);
                        return null;
                    });
            log.debug(
                    "审计日志已记录: actionPresent={}, userIdPresent={}",
                    event.getAction() != null,
                    event.getUserId() != null);
        } catch (Exception e) {
            log.warn(
                    "写入审计日志失败: actionPresent={}, userIdPresent={}, errorType={},"
                            + " errorMessageLength={}",
                    event.getAction() != null,
                    event.getUserId() != null,
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
        }
    }
}
