package com.shiyu.ai.governance.implementation.usage.config;

import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.implementation.usage.event.UsageMeasurementKafkaConsumer;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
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
 * 用量事件的 Kafka 消费装配：消费工厂、死信生产者与监听容器工厂。
 *
 * <p>只在组装引入 event-kafka 时生效：消费 {@code shiyu.domain-events.v1}
 * 主题的用量事件。确认模式为逐记录确认；落库或解析失败时固定退避重试 3 次，仍
 * 失败投递到死信主题（与 outbox relay 的死信主题一致），不静默丢弃。
 * 消费组默认从最早位点起消费，重复投递由 {@code record()} 的唯一约束去重。
 *
 * <p>bean 名带 usage 前缀且参数按名注入：同一上下文里还有 Agent/Audit 消费端
 * 与 relay producer 的同类型 bean（ConsumerFactory / ProducerFactory /
 * KafkaTemplate），按类型注入会歧义。
 */
@Configuration
public class UsageKafkaConsumerConfiguration {

    /**
     * Kafka 类在类路径上才解析的内嵌配置：全部 @Bean 方法签名引用 spring-kafka
     * 类型，若直接挂在外层类上，spring-kafka 缺失时其他条件的内省会抛
     * NoClassDefFoundError；内嵌类被条件跳过则不会被内省。
     */
    @Configuration
    @ConditionalOnClass(
            name = {
                "com.shiyu.ai.common.event.config.KafkaEventAutoConfiguration",
                "org.springframework.kafka.core.ConsumerFactory"
            })
    static class KafkaConsumerBeans {


        /**
         * 创建用量事件的 Kafka 消费工厂：字符串反序列化、关闭自动提交（由容器逐
         * 记录确认），无已提交位点时从最早消息开始消费。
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
         * 创建死信投递的生产工厂：字符串序列化、{@code acks=all} 且开启幂等，
         * 避免重试耗尽的用量事件在投递死信时丢失或重复。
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
         * 以死信生产工厂创建 {@code KafkaTemplate}，供监听容器的死信恢复器投递
         * 重试耗尽的失败消息。
         *
         * @param factory 死信投递用的 Kafka 生产工厂，按名注入避免同类型冲突。
         * @return 死信投递用的 Kafka 模板。
         */
        @Bean
        public KafkaTemplate<String, String> usageDeadLetterKafkaTemplate(
                @Qualifier("usageDeadLetterProducerFactory")
                        ProducerFactory<String, String> factory) {
            return new KafkaTemplate<>(factory);
        }

        /**
         * 创建用量监听容器工厂：逐记录确认；消费失败按 1 秒固定间隔重试 3 次，
         * 仍失败则把原消息投递到死信主题的同分区。
         *
         * @param consumerFactory 用量事件的 Kafka 消费工厂，按名注入。
         * @param deadLetterTemplate 死信投递用的 Kafka 模板，按名注入。
         * @param properties 事件基础设施配置，提供死信主题。
         * @param autoStartup 是否随容器启动监听。
         * @return 用量事件的监听容器工厂。
         */
        @Bean
        public ConcurrentKafkaListenerContainerFactory<String, String> usageListenerContainerFactory(
                @Qualifier("usageConsumerFactory") ConsumerFactory<String, String> consumerFactory,
                @Qualifier("usageDeadLetterKafkaTemplate")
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

        /**
         * 注册用量 Kafka 消费者（原 @Component 扫描注册改为条件化 @Bean：
         * 方法签名含 kafka 类型，spring-kafka 缺失时被扫描内省会抛
         * NoClassDefFoundError）。
         *
         * @param usageGovernance 用量记账契约（落库入口）
         * @return 用量 Kafka 消费者
         */
        @Bean
        public UsageMeasurementKafkaConsumer usageMeasurementKafkaConsumer(
                UsageGovernance usageGovernance) {
            return new UsageMeasurementKafkaConsumer(usageGovernance);
        }
    }
}
