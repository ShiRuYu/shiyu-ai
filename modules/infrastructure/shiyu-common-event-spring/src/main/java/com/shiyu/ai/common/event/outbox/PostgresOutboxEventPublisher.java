package com.shiyu.ai.common.event.outbox;

import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

/**
 * JDBC outbox 的 relay（spring 实现）：把 outbox 表里的行投递到进程内 Spring 事件总线。
 *
 * <p>定位：不依赖任何外部 broker 的持久化投递。事件先随业务事务原子写入 outbox 表，
 * 再由 relay 以 {@link OutboxRelayedEvent} 的形式发给进程内订阅者；投递失败按指数退避
 * 重试，耗尽后行进死信终态（dead_lettered_at 置值，payload 保留供人工恢复）。由 {@code shiyu.infrastructure.event.outbox-enabled=true} 启用（引入 kafka
 * 实现时本路不装配）。
 *
 * <p>relay 语义与 Kafka 路完全一致，只差投递目标：每行先原子认领（claimed_by/claimed_until
 * 租约，默认 60 秒），只有认领成功的实例才投递，多实例下同一行不会重复投递；租约过期后
 * 可被其他实例重认领。投递失败按指数退避写 next_attempt_at，未到重试时间不参与 relay。
 * 与 Kafka 路不同的是这里没有第二条死信通道：投递次数达到 maxAttempts 后直接进死信
 * 终态，deadLetterMaxAttempts 对本路不适用。
 *
 * <p>投递成功指同步派发给全部订阅者且无人抛错；异步（{@code @Async}）订阅者的失败 relay
 * 看不到，需订阅方自己处理。消费必须是幂等的（至少一次投递）。
 */
@Slf4j
public final class PostgresOutboxEventPublisher extends JdbcOutboxEventPublisher {

    /**
     * 进程内事件发布器，relay 把 outbox 行投递到这里。
     */
    private final ApplicationEventPublisher applicationEvents;

    /**
     * 在基类建表基础上保存进程内事件发布器作为 relay 投递目标。
     *
     * @param jdbc outbox 表的读写通道
     * @param properties 事件配置，提供 relay 参数
     * @param applicationEvents relay 把 outbox 行投递到的进程内事件总线
     */
    public PostgresOutboxEventPublisher(
            JdbcTemplate jdbc,
            EventInfrastructureProperties properties,
            ApplicationEventPublisher applicationEvents) {
        super(jdbc, properties);
        this.applicationEvents = applicationEvents;
    }

    /**
     * 落 outbox 行后触发一轮 relay：有调用方事务时等提交后投递，无事务时立即投递。
     *
     * <p>outbox 行写入参与调用方事务；relay 不在事务内同步执行——业务事务未提交前 outbox 行对其他
     * 连接不可见，立即 relay 会把未提交事务的事件先发出，事务回滚后事件无法收回。因此有事务时
     * relay 注册到 afterCommit，事务提交后才投递；无事务时直接 relay。
     *
     * @param event 待发布信封，tenantId 必填且须与当前租户作用域一致
     */
    @Override
    @Transactional
    public void publish(DomainEventEnvelope<?> event) {
        super.publish(event);
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            try {
                                relayPending();
                            } catch (RuntimeException relayError) {
                                // afterCommit 里抛错不影响已提交的事务；定时 relay 下个周期会再试。
                                log.warn(
                                        "after-commit relay failed, scheduled relay will retry",
                                        relayError);
                            }
                        }
                    });
        } else {
            relayPending();
        }
    }

    /**
     * 定时 relay 一轮：轮询待投递行，逐行原子认领后以 OutboxRelayedEvent 形式投递到
     * 进程内事件总线；尝试次数耗尽直接进死信终态。
     *
     * <p>单行处理失败只影响该行（记错并写下次重试时间），不打断整批 relay。
     */
    @Scheduled(fixedDelayString = "${shiyu.infrastructure.event.relay-interval-ms:5000}")
    public void relayPending() {
        purgePublished();
        int batchSize = Math.max(1, properties.getRelayBatchSize());
        Instant now = Instant.now();
        Timestamp nowTs = Timestamp.from(now);
        Timestamp leaseUntil =
                Timestamp.from(now.plusSeconds(Math.max(1, properties.getRelayLeaseSeconds())));
        for (Map<String, Object> record : fetchPendingRows(batchSize)) {
            String eventId = String.valueOf(record.get("event_id"));
            int attempts = record.get("attempts") instanceof Number number ? number.intValue() : 0;
            int nextAttempt = attempts + 1;
            // 原子认领：失败说明被其他实例抢先，跳过本行。
            if (!tryClaim(eventId, leaseUntil, nowTs)) {
                continue;
            }
            if (nextAttempt > properties.getMaxAttempts()) {
                // 无第二条死信通道：投递次数耗尽即进死信终态；保留上一次的 last_error
                // 根因摘要，不用固定文案覆盖掉。
                Object previousError = record.get("last_error");
                log.error(
                        "outbox event delivery exhausted attempts, marking dead-lettered:"
                                + " eventId={}, eventType={}, attempts={}, lastError={}",
                        eventId,
                        record.get("event_type"),
                        nextAttempt,
                        previousError);
                markDeadLettered(
                        eventId,
                        previousError == null
                                ? "max-attempts-exceeded"
                                : String.valueOf(previousError),
                        Instant.now());
                continue;
            }
            try {
                applicationEvents.publishEvent(toRelayedEvent(record));
                if (!markPublished(eventId, Instant.now())) {
                    log.warn(
                            "outbox mark-published fenced out (lease lost): eventId={}",
                            eventId);
                }
            } catch (RuntimeException deliveryError) {
                // 同步订阅者抛错即本次投递失败：记日志、写下次重试时间（指数退避）、释放认领。
                Throwable root = unwrap(deliveryError);
                log.warn(
                        "outbox event delivery failed, will retry: eventId={},"
                                + " eventType={}, attempt={}",
                        eventId,
                        record.get("event_type"),
                        nextAttempt,
                        root);
                markRetry(
                        eventId,
                        errorSummary(deliveryError),
                        Instant.now().plusSeconds(backoffSeconds(nextAttempt)));
            }
        }
    }

    private OutboxRelayedEvent toRelayedEvent(Map<String, Object> record) {
        return new OutboxRelayedEvent(
                String.valueOf(record.get("event_id")),
                String.valueOf(record.get("event_type")),
                new TenantId(((Number) record.get("tenant_id")).longValue()),
                new UserId(((Number) record.get("user_id")).longValue()),
                new CorrelationId(String.valueOf(record.get("correlation_id"))),
                ((Timestamp) record.get("occurred_at")).toInstant(),
                String.valueOf(record.get("payload")));
    }
}
