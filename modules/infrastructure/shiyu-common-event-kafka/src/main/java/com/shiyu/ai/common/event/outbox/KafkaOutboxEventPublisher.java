package com.shiyu.ai.common.event.outbox;

import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;

/**
 * Kafka 路 outbox 发布器：publish 先把事件落 outbox 行，relay 再把 payload 投递到 Kafka 主题（key 为 tenant_id）。
 *
 * <p>relay 语义：每行先原子认领（claimed_by/claimed_until 租约，默认 60 秒），只有认领成功的实例才投递，
 * 多实例下同一行不会重复投递；租约过期后可被其他实例重认领。投递失败按指数退避写 next_attempt_at，
 * 未到重试时间不参与 relay；主 topic 投递达到 maxAttempts 后改投死信 topic，死信投递再失败
 * deadLetterMaxAttempts 次后行记录进入死信终态（dead_lettered_at 置值，payload 仍保留在行内供人工恢复），
 * 并记一条 ERROR 日志。
 */
@Slf4j
public final class KafkaOutboxEventPublisher extends JdbcOutboxEventPublisher {

    /**
     * relay 向 Kafka 发送信封 JSON 的模板。
     */
    private final KafkaTemplate<String, String> kafka;

    /**
     * 在基类建表基础上保存 Kafka 发送模板。
     *
     * @param jdbc outbox 表的读写通道
     * @param properties 事件配置，提供主题及 relay 参数
     * @param kafka relay 向 Kafka 发送信封 JSON 的模板
     */
    public KafkaOutboxEventPublisher(
            JdbcTemplate jdbc,
            EventInfrastructureProperties properties,
            KafkaTemplate<String, String> kafka) {
        super(jdbc, properties);
        this.kafka = kafka;
    }

    /**
     * 落 outbox 行后触发一轮 relay：有调用方事务时等提交后投递，无事务时立即投递。
     *
     * <p>outbox 行写入参与调用方事务；relay 不在事务内同步执行——业务事务未提交前 outbox 行对其他
     * 连接不可见，立即 relay 会把未提交事务的事件先发到 Kafka，事务回滚后事件无法收回。因此有事务时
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
     * 定时 relay 一轮：取到期未发布行，逐行原子认领后按已尝试次数投主主题或死信主题；
     * 认领失败说明被其他实例抢先，跳过该行。投递结果异步回调更新行状态。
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
            String eventType = String.valueOf(record.get("event_type"));
            Object previousError = record.get("last_error");
            String key = String.valueOf(record.get("tenant_id"));
            String payload = String.valueOf(record.get("payload"));
            int attempts = record.get("attempts") instanceof Number number ? number.intValue() : 0;
            int nextAttempt = attempts + 1;
            // 原子认领：失败说明被其他实例抢先，跳过本行。
            if (!tryClaim(eventId, leaseUntil, nowTs)) {
                continue;
            }
            if (nextAttempt <= properties.getMaxAttempts()) {
                sendToTopic(
                        properties.getTopic(), key, payload, eventId, eventType,
                        previousError, nextAttempt, false);
            } else {
                sendToTopic(
                        properties.getDeadLetterTopic(), key, payload, eventId, eventType,
                        previousError, nextAttempt, true);
            }
        }
    }

    private void sendToTopic(
            String topic,
            String key,
            String payload,
            String eventId,
            String eventType,
            Object previousError,
            int nextAttempt,
            boolean deadLetter) {
        try {
            kafka.send(topic, key, payload)
                    .whenComplete(
                            (result, error) -> {
                                try {
                                    handleSendOutcome(
                                            eventId, eventType, previousError, nextAttempt,
                                            deadLetter, error);
                                } catch (RuntimeException callbackError) {
                                    // 异步回调无人观察：mark 失败必须落日志，行靠租约过期重投。
                                    log.error(
                                            "outbox kafka callback failed: eventId={},"
                                                    + " eventType={}",
                                            eventId,
                                            eventType,
                                            callbackError);
                                }
                            });
        } catch (RuntimeException sendError) {
            // send() 同步抛错（如 producer 无法获取）与异步失败同等处理，避免一次抛错打断整批 relay。
            handleSendOutcome(
                    eventId, eventType, previousError, nextAttempt, deadLetter, sendError);
        }
    }

    private void handleSendOutcome(
            String eventId,
            String eventType,
            Object previousError,
            int nextAttempt,
            boolean deadLetter,
            Throwable error) {
        Instant now = Instant.now();
        if (error == null) {
            boolean marked =
                    deadLetter
                            ? markDeadLettered(
                                    eventId,
                                    previousError == null
                                            ? null
                                            : String.valueOf(previousError),
                                    now)
                            : markPublished(eventId, now);
            if (!marked) {
                log.warn(
                        "outbox mark fenced out (lease lost): eventId={}, eventType={}",
                        eventId,
                        eventType);
            }
            return;
        }
        // Kafka 异步失败常被 CompletionException 包装，先解包到根因再记日志与落库。
        Throwable root = unwrap(error);
        String summary = errorSummary(error);
        if (!deadLetter) {
            // 主 topic 失败：记日志、写下次重试时间（指数退避）、释放认领。
            log.warn(
                    "outbox event delivery to kafka failed, will retry: eventId={},"
                            + " eventType={}, attempt={}",
                    eventId,
                    eventType,
                    nextAttempt,
                    root);
            markRetry(eventId, summary, now.plusSeconds(backoffSeconds(nextAttempt)));
            return;
        }
        // 死信 topic 也失败：退避重试；耗尽后进死信终态并告警，payload 仍保留在行内供人工恢复。
        if (nextAttempt >= properties.getMaxAttempts() + properties.getDeadLetterMaxAttempts()) {
            log.error(
                    "outbox event dead-letter delivery exhausted attempts, marking"
                            + " dead-lettered: eventId={}, eventType={}, attempts={}",
                    eventId,
                    eventType,
                    nextAttempt,
                    root);
            markDeadLettered(eventId, summary, now);
        } else {
            log.warn(
                    "outbox event dead-letter delivery failed, will retry: eventId={},"
                            + " eventType={}, attempt={}",
                    eventId,
                    eventType,
                    nextAttempt,
                    root);
            markRetry(eventId, summary, now.plusSeconds(backoffSeconds(nextAttempt)));
        }
    }
}
