package com.shiyu.ai.common.event.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * {@code shiyu.infrastructure.event.*} 配置：outbox relay 的间隔、批量、租约、退避与
 * 死信参数，以及 Kafka 实现的主题与 broker 地址。
 *
 * <p>投递方式不再由配置选择：引入哪个实现模块用哪个——
 * {@code shiyu-common-event-spring} 为默认（进程内直发，可选 JDBC outbox），
 * {@code shiyu-common-event-kafka} 引入后以 Kafka relay 优先装配。
 */
@ConfigurationProperties(prefix = "shiyu.infrastructure.event")
@Getter
@Setter
public class EventInfrastructureProperties {

    /**
     * 是否启用 JDBC outbox（仅 spring 实现）：false 时进程内直发不落库；
     * true 时事件先随业务事务落 outbox 表，再由 relay 投递到进程内事件总线。
     * 引入 kafka 实现时本开关不生效，始终走 Kafka outbox。
     */
    private boolean outboxEnabled = false;
    /**
     * 是否显式启用 JDBC 消费去重器（inbox 表）：默认 false。去重器只在至少一次
     * 投递的模式下有意义——outbox-enabled=true 或引入 kafka 实现时自动装配，
     * 无需本开关；默认进程内直发模式不装配、不要求数据库、不建 inbox 表。
     * 本开关供进程内模式下仍想手动使用去重器的场景显式开启（开启即要求
     * JdbcTemplate 可用且启动时建表）。
     */
    private boolean dedupEnabled = false;
    /**
     * Kafka 主主题，relay 把信封 JSON 投递到这里；仅 kafka 实现使用。
     */
    private String topic = "shiyu.domain-events.v1";
    /**
     * Kafka broker 地址列表；仅 kafka 实现使用。
     */
    private String bootstrapServers = "127.0.0.1:9092";
    /**
     * 主主题投递耗尽 maxAttempts 后改投的死信主题；仅 kafka 实现使用。
     */
    private String deadLetterTopic = "shiyu.domain-events.v1.dlq";
    /**
     * outbox relay 轮询间隔（毫秒），作为定时任务的 fixedDelay。
     */
    private long relayIntervalMs = 5000L;
    /**
     * 每轮 relay 最多取出的待投递行数。
     */
    private int relayBatchSize = 100;
    /**
     * 主投递的最大尝试次数；超过后 Kafka 路改投死信主题，spring outbox 路直接进死信终态。
     */
    private int maxAttempts = 5;
    /**
     * relay 认领一行的租约秒数：租约内其他实例跳过该行，过期后可重认领。
     * 必须大于单次投递超时（deliveryTimeoutMs），否则在途投递未完成租约先过期，
     * 行会被其他实例重认领造成重复投递。
     */
    private long relayLeaseSeconds = 60L;
    /**
     * 单次投递超时（毫秒）：Kafka 路写入 producer 的 delivery.timeout.ms 与
     * max.block.ms；校验要求租约严格大于它。
     */
    private long deliveryTimeoutMs = 30000L;
    /**
     * 投递失败后退避的基数秒：下次重试时间 = now +
     * min(base * 2^(attempts-1), relayBackoffMaxSeconds)。
     */
    private long relayBackoffBaseSeconds = 5L;
    /**
     * 投递失败后退避的上限秒。
     */
    private long relayBackoffMaxSeconds = 300L;
    /**
     * 主 topic 投递达到 maxAttempts 后，死信 topic 投递的额外重试次数；
     * 耗尽后行记录进入死信终态（dead_lettered_at 置值），不再参与 relay。
     */
    private int deadLetterMaxAttempts = 3;
    /**
     * 已发布 outbox 行的保留天数：relay 每轮清理 published_at 早于该天数的行，
     * 防止 outbox 表无限累积；死信终态行不清理，保留 payload 供人工恢复。
     */
    private long publishedRetentionDays = 7L;

    /**
     * 校验配置合法性：relay 间隔、批量、租约、退避、死信与保留参数须为正数，
     * 且租约必须严格大于单次投递超时；不满足抛 {@link IllegalArgumentException}
     * 阻止启动。Kafka 主题/broker 非空由 {@link #validateKafka()} 在 kafka
     * 实现装配时校验，spring 实现不要求填写。
     */
    public void validate() {
        if (relayIntervalMs <= 0 || relayBatchSize <= 0 || maxAttempts <= 0) {
            throw new IllegalArgumentException("事件 relay 参数必须为正数");
        }
        if (relayLeaseSeconds <= 0
                || relayBackoffBaseSeconds <= 0
                || relayBackoffMaxSeconds <= 0
                || deadLetterMaxAttempts <= 0
                || publishedRetentionDays <= 0) {
            throw new IllegalArgumentException("事件 relay 认领/退避/死信/保留参数必须为正数");
        }
        if (deliveryTimeoutMs <= 0 || relayLeaseSeconds * 1000L <= deliveryTimeoutMs) {
            throw new IllegalArgumentException(
                    "事件 relay 租约必须大于单次投递超时: relayLeaseSeconds="
                            + relayLeaseSeconds
                            + ", deliveryTimeoutMs="
                            + deliveryTimeoutMs);
        }
    }

    /**
     * 校验 Kafka 实现所需配置：主题、broker、死信主题须非空，并在通用校验
     * （含租约大于投递超时）基础上执行；仅 kafka 实现装配时调用。
     */
    public void validateKafka() {
        validate();
        if (topic == null
                || topic.isBlank()
                || bootstrapServers == null
                || bootstrapServers.isBlank()
                || deadLetterTopic == null
                || deadLetterTopic.isBlank()) {
            throw new IllegalArgumentException(
                    "Kafka event infrastructure requires topic, bootstrap-servers and"
                            + " dead-letter-topic");
        }
    }
}
