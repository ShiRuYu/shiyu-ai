package com.shiyu.ai.governance.implementation.usage.config;

import com.shiyu.ai.common.event.config.EventInfrastructureProperties;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.util.HashMap;
import java.util.Map;

/**
 * 定义 用量 Kafka 消费端 基础设施或应用能力的配置项及装配规则。
 *
 * <p>只在事件 provider 为 kafka 时生效：消费 {@code shiyu.domain-events.v1}
 * 主题的用量事件。确认模式为逐记录确认；落库或解析失败时固定退避重试 3 次，仍
 * 失败投递到死信主题（与 outbox relay 的死信主题一致），不静默丢弃。
 * 消费组默认从最早位点起消费，重复投递由 {@code record()} 的唯一约束去重。
 */
@Configuration
@ConditionalOnProperty(
        prefix = "shiyu.infrastructure.event",
        name = "provider",
        havingValue = "kafka")
public class UsageKafkaConsumerConfiguration {

    /**
     * 执行 用量 Kafka 消费端 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param properties 事件基础设施配置，提供 Kafka 地址与主题。
     * @param consumerGroup 消费组 id。
     * @return 用量事件的 Kafka 消费工厂。
     */
    @Bean
    public ConsumerFactory<String, String> usageConsumerFactory(
            EventInfrastructureProperties properties,
            @Value("${shiyu.infrastructure.event.usage-consumer-group:shiyu-governance-usage}")
                    String consumerGroup) {
        Map<String, Object> config = new HashMap<>();
        config.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.GROUP_ID_CONFIG, consumerGroup);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        return new DefaultKafkaConsumerFactory<>(config);
    }

    /**
     * 执行 用量 Kafka 消费端 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param properties 事件基础设施配置，提供 Kafka 地址。
     * @return 死信投递用的 Kafka 生产工厂。
     */
    @Bean
    public ProducerFactory<String, String> usageDeadLetterProducerFactory(
            EventInfrastructureProperties properties) {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        return new DefaultKafkaProducerFactory<>(config);
    }

    /**
     * 执行 用量 Kafka 消费端 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param factory 死信投递用的 Kafka 生产工厂。
     * @return 死信投递用的 Kafka 模板。
     */
    @Bean
    public KafkaTemplate<String, String> usageDeadLetterKafkaTemplate(
            ProducerFactory<String, String> factory) {
        return new KafkaTemplate<>(factory);
    }

    /**
     * 执行 用量 Kafka 消费端 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param consumerFactory 用量事件的 Kafka 消费工厂。
     * @param deadLetterTemplate 死信投递用的 Kafka 模板。
     * @param properties 事件基础设施配置，提供死信主题。
     * @param autoStartup 是否随容器启动监听。
     * @return 用量事件的监听容器工厂。
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> usageListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            KafkaTemplate<String, String> deadLetterTemplate,
            EventInfrastructureProperties properties,
            @Value("${spring.kafka.listener.auto-startup:true}") boolean autoStartup) {
        ConcurrentKafkaListenerContainerFactory<String, String> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setAutoStartup(autoStartup);
        factory.setCommonErrorHandler(
                new DefaultErrorHandler(
                        new DeadLetterPublishingRecoverer(
                                deadLetterTemplate,
                                (record, exception) ->
                                        new TopicPartition(
                                                properties.getDeadLetterTopic(),
                                                record.partition())),
                        new FixedBackOff(1000L, 3L)));
        return factory;
    }
}
