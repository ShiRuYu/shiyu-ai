package com.shiyu.ai.common.event.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

import java.util.Locale;
import java.util.Set;

/**
 * {@code shiyu.infrastructure.event.*} 配置：选择事件 provider，并给出 outbox relay 的
 * 间隔、批量、租约、退避与死信参数；provider=kafka 时另需主题与 broker 地址。
 */
@ConfigurationProperties(prefix = "shiyu.infrastructure.event")
@Getter
@Setter
public class EventInfrastructureProperties {

    /**
     * 事件投递方式：in-process（默认）/ postgres-outbox / kafka，归一规则见 normalizedProvider。
     */
    private String provider = "in-process";
    /**
     * Kafka 主主题，relay 把信封 JSON 投递到这里；仅 provider=kafka 时使用。
     */
    private String topic = "shiyu.domain-events.v1";
    /**
     * Kafka broker 地址列表；仅 provider=kafka 时使用。
     */
    private String bootstrapServers = "127.0.0.1:9092";
    /**
     * 主主题投递耗尽 maxAttempts 后改投的死信主题；仅 provider=kafka 时使用。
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
     * 主投递的最大尝试次数；超过后 Kafka 路改投死信主题，postgres-outbox 路直接进死信终态。
     */
    private int maxAttempts = 5;
    /**
     * relayLeaseSeconds 属性，relay 认领一行的租约秒数：租约内其他实例跳过该行，过期后可重认领。
     */
    private long relayLeaseSeconds = 60L;
    /**
     * relayBackoffBaseSeconds 属性，投递失败后退避的基数秒：下次重试时间 = now +
     * min(base * 2^(attempts-1), relayBackoffMaxSeconds)。
     */
    private long relayBackoffBaseSeconds = 5L;
    /**
     * relayBackoffMaxSeconds 属性，投递失败后退避的上限秒。
     */
    private long relayBackoffMaxSeconds = 300L;
    /**
     * deadLetterMaxAttempts 属性，主 topic 投递达到 maxAttempts 后，死信 topic 投递的额外重试次数；
     * 耗尽后行记录进入死信终态（dead_lettered_at 置值），不再参与 relay。
     */
    private int deadLetterMaxAttempts = 3;

    /**
     * 归一 provider 取值：null 或空白回退 in-process，其余去首尾空白并转小写；
     * 是否为受支持的取值不在此判断，由 {@link #validate()} 负责。
     *
     * @return 规范化后的 provider 名
     */
    public String normalizedProvider() {
        return provider == null || provider.isBlank()
                ? "in-process"
                : provider.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 校验配置合法性：provider 须在 in-process/postgres-outbox/kafka 内，relay 间隔、
     * 批量、租约、退避与死信参数须为正数，provider=kafka 时主题、broker、死信主题
     * 须非空；任一不满足抛 {@link IllegalArgumentException} 阻止启动。
     */
    public void validate() {
        Set<String> supported = Set.of("in-process", "postgres-outbox", "kafka");
        if (!supported.contains(normalizedProvider())) {
            throw new IllegalArgumentException(
                    "不支持的事件 provider: " + provider + "，可用类型: " + supported);
        }
        if (relayIntervalMs <= 0 || relayBatchSize <= 0 || maxAttempts <= 0) {
            throw new IllegalArgumentException("事件 relay 参数必须为正数");
        }
        if (relayLeaseSeconds <= 0
                || relayBackoffBaseSeconds <= 0
                || relayBackoffMaxSeconds <= 0
                || deadLetterMaxAttempts <= 0) {
            throw new IllegalArgumentException("事件 relay 认领/退避/死信参数必须为正数");
        }
        if ("kafka".equals(normalizedProvider())
                && (topic == null
                        || topic.isBlank()
                        || bootstrapServers == null
                        || bootstrapServers.isBlank()
                        || deadLetterTopic == null
                        || deadLetterTopic.isBlank())) {
            throw new IllegalArgumentException(
                    "Kafka provider requires topic, bootstrap-servers and dead-letter-topic");
        }
    }
}
