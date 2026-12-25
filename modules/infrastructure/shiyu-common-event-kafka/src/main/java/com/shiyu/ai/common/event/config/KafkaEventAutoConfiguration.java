package com.shiyu.ai.common.event.config;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.outbox.KafkaOutboxEventPublisher;
import com.shiyu.ai.common.event.support.EventConsumptionDeduplicator;
import com.shiyu.ai.common.event.support.JdbcEventConsumptionDeduplicator;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka 事件实现装配（引入 shiyu-common-event-kafka 即生效）：事件先随业务
 * 事务落 outbox 表，再由 relay 投递到 Kafka 主题，失败退避、耗尽进死信主题。
 *
 * <p>以 {@code @AutoConfigureBefore} 排在 spring 实现之前装配，spring 实现的
 * 发布器因 {@link ConditionalOnMissingBean} 退让——两个实现都引入时 Kafka
 * 优先，不再靠 provider 属性切换。{@link EnableKafka} 内聚在此，消费端的
 * {@code @KafkaListener} 随本模块引入而生效。
 *
 * <p>Kafka 是至少一次投递，消费去重器随本实现一并装配（spring 实现的去重器
 * 条件装配只覆盖 outbox / 显式开启，覆盖不到 outbox-enabled=false 的 Kafka
 * 模式）；默认进程内直发模式则不装配去重器、不建 inbox 表。
 */
@AutoConfiguration(
        beforeName = "com.shiyu.ai.common.event.config.SpringEventAutoConfiguration")
@ConditionalOnClass(KafkaTemplate.class)
@EnableKafka
@EnableConfigurationProperties(EventInfrastructureProperties.class)
public class KafkaEventAutoConfiguration {

    /**
     * producer 工厂：字符串序列化、acks=all、幂等、单连接最多 5 个在途请求；
     * delivery.timeout.ms 与 max.block.ms 显式取配置的单次投递超时，校验已
     * 保证它严格小于 relay 租约，在途投递不会因租约过期被重认领重复投递。
     *
     * @param properties 事件配置，提供 bootstrap-servers 与投递超时
     * @return Kafka producer 工厂（bean 名 eventProducerFactory，避免与消费端
     *     死信 producer 等同类型 bean 冲突）
     */
    @Bean(name = "eventProducerFactory")
    @ConditionalOnMissingBean(name = "eventProducerFactory")
    public ProducerFactory<String, String> eventProducerFactory(
            EventInfrastructureProperties properties) {
        properties.validateKafka();
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        config.put(
                ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG,
                (int) properties.getDeliveryTimeoutMs());
        config.put(
                ProducerConfig.MAX_BLOCK_MS_CONFIG, (int) properties.getDeliveryTimeoutMs());
        return new DefaultKafkaProducerFactory<>(config);
    }

    /**
     * 发送模板：relay 以它把信封 JSON 发到主主题或死信主题（key 为 tenant_id）。
     *
     * @param eventProducerFactory 上面装配的 producer 工厂，按名注入避免同类型冲突
     * @return Kafka 发送模板（bean 名 eventKafkaTemplate）
     */
    @Bean(name = "eventKafkaTemplate")
    @ConditionalOnMissingBean(name = "eventKafkaTemplate")
    public KafkaTemplate<String, String> eventKafkaTemplate(
            @Qualifier("eventProducerFactory")
                    ProducerFactory<String, String> eventProducerFactory) {
        return new KafkaTemplate<>(eventProducerFactory);
    }

    /**
     * Kafka outbox 发布器：落 outbox 行后 relay 到 Kafka 主题。
     *
     * @param jdbc outbox 表读写通道
     * @param properties 事件配置，提供主题及 relay 参数
     * @param eventKafkaTemplate relay 发送模板，按名注入
     * @return Kafka 领域事件发布器
     */
    @Bean
    @ConditionalOnMissingBean(DomainEventPublisher.class)
    public DomainEventPublisher kafkaEventPublisher(
            JdbcTemplate jdbc,
            EventInfrastructureProperties properties,
            @Qualifier("eventKafkaTemplate") KafkaTemplate<String, String> eventKafkaTemplate) {
        properties.validateKafka();
        return new KafkaOutboxEventPublisher(jdbc, properties, eventKafkaTemplate);
    }

    /**
     * JDBC 消费去重器：(consumer, eventId) 落 inbox 表判重。Kafka 模式至少
     * 一次投递，去重器随实现装配供消费端幂等使用；构造时幂等建 inbox 表。
     *
     * @param jdbc inbox 表读写通道
     * @return 事件消费去重器
     */
    @Bean
    @ConditionalOnMissingBean(EventConsumptionDeduplicator.class)
    public EventConsumptionDeduplicator eventConsumptionDeduplicator(JdbcTemplate jdbc) {
        return new JdbcEventConsumptionDeduplicator(jdbc);
    }
}
