package com.shiyu.ai.agent.implementation.service;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * 审计记录入口：普通记录经统一领域事件发布器以信封尽力投递（默认进程内直发，
 * {@code AuditEventListener} 异步落库），失败只记警告不影响业务；
 * recordSuccessRequired 则同步写入审计仓储，与业务变更同事务提交，写失败直接抛错。
 */
@Slf4j
@Service
public class AuditService {

    /**
     * 普通审计事件发布器，record 系列经它投递。
     */
    private final DomainEventPublisher eventPublisher;
    /** 用于在业务事务中持久化审计记录的仓储。 */
    private final AuditLogRepository auditLogRepository;

    /**
     * 只装配事件发布器的构造器，此时无同步审计仓储，recordSuccessRequired 会抛错。
     *
     * @param eventPublisher 普通审计事件发布器
     */
    public AuditService(DomainEventPublisher eventPublisher) {
        this(eventPublisher, null);
    }

    /**
     * 创建兼顾尽力发布事件与持久化审计记录的服务。
     *
     * @param eventPublisher 普通审计事件发布器。
     * @param auditLogRepository 必须同步写入时使用的审计仓储。
     */
    @Autowired
    public AuditService(
            DomainEventPublisher eventPublisher, AuditLogRepository auditLogRepository) {
        this.eventPublisher = eventPublisher;
        this.auditLogRepository = auditLogRepository;
    }

    /**
     * 组装审计事件信封并经统一发布器投递，detail 序列化为 JSON，租户与用户进信封；
     * 投递异常被吞并记警告，不向调用方抛出。租户或用户缺失时信封无法组装，
     * 该条审计丢弃并记警告（与用量事件无归属时丢弃一致），不伪造归属。
     */
    public void record(
            TenantId tenantId,
            Long userId,
            String ip,
            String action,
            String targetType,
            String targetId,
            Object detail,
            String result,
            String errorMsg,
            long durationMs) {
        try {
            String detailJson = detail != null ? JSONUtils.toJsonString(detail) : null;

            AuditEvent event =
                    new AuditEvent(
                            action,
                            targetType,
                            targetId,
                            detailJson,
                            ip,
                            result,
                            errorMsg,
                            durationMs);
            DomainEventEnvelope<AuditEvent> envelope =
                    new DomainEventEnvelope<>(
                            tenantId,
                            new UserId(userId),
                            CorrelationId.random(),
                            Instant.now(),
                            event);
            // outbox 实现要求信封租户与当前作用域一致，进程内直发不校验，统一在租户作用域内发布。
            TenantScope.withTenant(
                    tenantId,
                    () -> {
                        eventPublisher.publish(envelope);
                        return null;
                    });
        } catch (Exception e) {
            log.warn("记录审计日志失败: action={}", action, e);
        }
    }

    /**
     * 以 SUCCESS 结果投递审计事件，无错误信息、耗时记 0。
     */
    public void recordSuccess(
            TenantId tenantId,
            Long userId,
            String ip,
            String action,
            String targetType,
            String targetId,
            Object detail) {
        record(tenantId, userId, ip, action, targetType, targetId, detail, "SUCCESS", null, 0);
    }

    /**
     * 同步写入必须与业务状态变更共同提交的成功审计记录。
     *
     * @param tenantId 当前租户
     * @param userId 操作者
     * @param ip 请求来源地址
     * @param action 操作名称
     * @param targetType 目标类型
     * @param targetId 目标标识
     * @param detail 审计详情
     */
    public void recordSuccessRequired(
            TenantId tenantId,
            Long userId,
            String ip,
            String action,
            String targetType,
            String targetId,
            Object detail) {
        if (auditLogRepository == null) {
            throw new IllegalStateException("required audit repository is unavailable");
        }
        AuditLogBO record = new AuditLogBO();
        record.setTenantId(tenantId.value());
        record.setUserId(userId);
        record.setAction(action);
        record.setTargetType(targetType);
        record.setTargetId(targetId);
        record.setDetail(detail != null ? JSONUtils.toJsonString(detail) : null);
        record.setIp(ip);
        record.setResult("SUCCESS");
        record.setDurationMs(0L);
        record.setCreateTime(LocalDateTime.now());
        TenantScope.withTenant(
                tenantId,
                () -> {
                    auditLogRepository.insert(tenantId, record);
                    return null;
                });
    }

    /**
     * 以 FAILED 结果投递审计事件并带错误信息，耗时记 0。
     */
    public void recordFailure(
            TenantId tenantId,
            Long userId,
            String ip,
            String action,
            String targetType,
            String targetId,
            Object detail,
            String errorMsg) {
        record(tenantId, userId, ip, action, targetType, targetId, detail, "FAILED", errorMsg, 0);
    }
}
