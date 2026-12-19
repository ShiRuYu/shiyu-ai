package com.shiyu.ai.common.event.config;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.outbox.KafkaOutboxEventPublisher;
import com.shiyu.ai.common.event.outbox.PostgresOutboxEventPublisher;
import com.shiyu.ai.common.event.publisher.InProcessEventPublisher;
import com.shiyu.ai.common.event.support.EventConsumptionDeduplicator;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import java.util.HashMap;
import java.util.Map;

/**
 * 定义 事件 Infrastructure 基础设施或应用能力的配置项及装配规则。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EventInfrastructureProperties.class)
public class EventInfrastructureConfiguration {

    /**
     * 执行 事件 Infrastructure 相关业务数据，并返回处理结果。
     *
     * @param properties 用于完成本次业务处理的 properties 参数。
     * @return 返回 事件 Infrastructure 相关操作生成的结果数据。
     */
    @Bean
    public EventProviderValidator eventProviderValidator(EventInfrastructureProperties properties) {
        properties.validate();
        return new EventProviderValidator(properties.normalizedProvider());
   }

   /**
    * 装配进程内事件发布器（provider=in-process 或未配置时的默认选择）：
    * 领域事件直接发到 Spring 事件总线，由同进程监听器同步接收，不落 outbox。
    *
    * @param publisher Spring 应用事件发布器，事件信封的实际投递通道
    * @return 进程内领域事件发布器
    */
   @Bean
   @Primary
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "provider",
           havingValue = "in-process",
           matchIfMissing = true)
   public DomainEventPublisher inProcessEventPublisher(
           ApplicationEventPublisher publisher) {
        return new InProcessEventPublisher(publisher);
   }

    /**
     * 装配 postgres-outbox 事件发布器（provider=postgres-outbox 时生效）：
     * 事件先随业务事务写入 outbox 表，再由 relay 投递到进程内事件总线供订阅者消费。
     *
     * @param jdbc outbox 表的读写通道（写入、认领、标记已发布或死信）
     * @param properties 事件基础设施配置，提供 relay 间隔、批量、租约与退避参数
     * @param publisher relay 的投递目标，outbox 行以进程内事件形式发到这里
     * @return 基于 JDBC outbox 的领域事件发布器
     */
    @Bean
    @Primary
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "provider",
            havingValue = "postgres-outbox")
   public DomainEventPublisher jdbcOutboxEventPublisher(
           JdbcTemplate jdbc,
           EventInfrastructureProperties properties,
           ApplicationEventPublisher publisher) {
        return new PostgresOutboxEventPublisher(jdbc, properties, publisher);
   }

    /**
     * 执行 事件 Infrastructure 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param event 本次流程携带的事件或业务数据。
     * @param provider 用于完成本次业务处理的 provider 参数。
     * @param kafka 用于完成本次业务处理的 kafka 参数。
     */
    @Bean
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "provider",
            havingValue = "kafka")
   public ProducerFactory<String, String> eventProducerFactory(
           EventInfrastructureProperties properties) {
        Map<String, Object> config = new HashMap<>();
        config.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, properties.getBootstrapServers());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        config.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        config.put(ProducerConfig.RETRIES_CONFIG, Integer.MAX_VALUE);
        config.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        return new DefaultKafkaProducerFactory<>(config);
   }

    /**
     * 执行 事件 Infrastructure 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param event 本次流程携带的事件或业务数据。
     * @param provider 用于完成本次业务处理的 provider 参数。
     * @param kafka 用于完成本次业务处理的 kafka 参数。
     */
    @Bean
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "provider",
            havingValue = "kafka")
   public KafkaTemplate<String, String> eventKafkaTemplate(
           ProducerFactory<String, String> factory) {
        return new KafkaTemplate<>(factory);
   }

    /**
     * 装配 Kafka 事件发布器（provider=kafka 时生效）：事件先随业务事务写入
     * outbox 表，再由 relay 投递到配置的 Kafka 主题，失败退避重试、耗尽进死信主题。
     *
     * @param jdbc outbox 表的读写通道（写入、认领、标记已发布或死信）
     * @param properties 事件基础设施配置，提供主题及 relay 间隔、批量、租约与退避参数
     * @param kafka relay 向 Kafka 发送事件信封 JSON 的模板
     * @return 基于 JDBC outbox 与 Kafka relay 的领域事件发布器
     */
    @Bean
    @Primary
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "provider",
            havingValue = "kafka")
   public DomainEventPublisher kafkaEventPublisher(
           JdbcTemplate jdbc,
            EventInfrastructureProperties properties,
            KafkaTemplate<String, String> kafka) {
        return new KafkaOutboxEventPublisher(jdbc, properties, kafka);
   }

    /**
     * 执行 事件 Infrastructure 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param event 本次流程携带的事件或业务数据。
     * @param provider 用于完成本次业务处理的 provider 参数。
     * @param kafka 用于完成本次业务处理的 kafka 参数。
     */
    @Bean
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "provider",
            havingValue = "kafka")
   public EventConsumptionDeduplicator eventConsumptionDeduplicator(JdbcTemplate jdbc) {
       return new EventConsumptionDeduplicator(jdbc);
    }

    /**
     * 封装 事件 Provider 相关的不可变数据及其字段约束。
     */
    public record EventProviderValidator(String provider) {}
}
