package com.shiyu.ai.agent.implementation.event.listener;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 把审计事件信封转成审计日志记录并落库：租户与用户取自信封，写入在信封租户的
 * 作用域内执行，创建时间取落库时刻。
 *
 * <p>三种投递模式共用同一处理逻辑 {@link #handle(DomainEventEnvelope)}：进程内直发时
 * 信封以 Spring 事件到达 {@link #onAuditEvent(DomainEventEnvelope)} 异步处理，写入失败
 * 只告警不阻断业务；JDBC outbox 与 Kafka 模式下信封 JSON 由
 * {@code AgentAuditOutboxRelayListener} / {@code AgentAuditKafkaConsumer} 解析后同步
 * 调用 {@code handle}，写入失败抛回 relay / 消费容器退避重试、耗尽进死信，不会因
 * 切换投递方式静默丢失，也不会与进程内入口重复落库同一事件。
 *
 * <p>参数用通配信封再按事件本体过滤：信封泛型在运行时擦除，声明
 * {@code DomainEventEnvelope<AuditEvent>} 无法靠 Spring 的泛型匹配精确分发，
 * 且会与总线上的其他领域事件信封互相串扰。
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
     * 进程内直发入口：异步落库审计事件，写入失败只记录 warn 日志、不阻断业务。
     *
     * @param envelope 领域事件信封；事件本体为审计事件时才处理，租户与用户取自信封
     */
    @Async
    @EventListener
    public void onAuditEvent(DomainEventEnvelope<?> envelope) {
        Objects.requireNonNull(envelope, "audit event envelope must not be null");
        if (!(envelope.event() instanceof AuditEvent event)) {
            return;
        }
        try {
            handle(envelope);
        } catch (Exception e) {
            log.warn(
                    "写入审计日志失败: action={}, userId={}",
                    event.getAction(),
                    envelope.userId().value(),
                    e);
        }
    }

    /**
     * 同步处理信封：审计事件组装成审计记录并在信封租户作用域内插入，非审计信封忽略。
     * 写入失败原样抛出，供 outbox relay / Kafka 消费容器判定投递失败并重试；
     * 至少一次投递下重投以信封 eventId 为幂等键，审计表唯一索引冲突时仓储跳过，不重复落库。
     *
     * @param envelope 领域事件信封；事件本体为审计事件时才处理，租户与用户取自信封
     */
    void handle(DomainEventEnvelope<?> envelope) {
        Objects.requireNonNull(envelope, "audit event envelope must not be null");
        if (!(envelope.event() instanceof AuditEvent event)) {
            return;
        }
        AuditLogBO record = new AuditLogBO();
        record.setEventId(envelope.eventId());
        record.setTenantId(envelope.tenantId().value());
        record.setUserId(envelope.userId().value());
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
                envelope.tenantId(),
                () -> {
                    auditLogRepository.insert(envelope.tenantId(), record);
                    return null;
                });
        log.debug(
                "审计日志已记录: actionPresent={}, userIdPresent={}",
                event.getAction() != null,
                envelope.userId() != null);
    }
}
