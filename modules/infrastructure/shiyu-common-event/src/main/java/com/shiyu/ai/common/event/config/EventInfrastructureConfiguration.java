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
 * 事件基础设施装配：按 {@code shiyu.infrastructure.event.provider} 三选一装配唯一的
 * {@code @Primary} 领域事件发布器（in-process 为默认、postgres-outbox、kafka），
 * 并提供 Kafka producer 与消费去重器等配套 bean。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EventInfrastructureProperties.class)
public class EventInfrastructureConfiguration {

    /**
     * 启动期校验事件配置并留存规范化后的 provider：非法 provider 或 relay 参数在此
     * 直接失败，而不是拖到首次发布事件时才暴露。
     *
     * @param properties 事件基础设施配置，校验对象
     * @return 仅承载已校验、已规范化 provider 名的标记 bean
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
     * provider=kafka 时创建 producer 工厂：字符串 key/value 序列化，acks=all、开启幂等、
     * 无限重试、单连接最多 5 个在途请求，保证 relay 投递不丢不重排到不可接受程度。
     *
     * @param properties 事件配置，提供 bootstrap-servers
     * @return Kafka producer 工厂，供 {@link #eventKafkaTemplate} 使用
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
     * provider=kafka 时用 producer 工厂创建发送模板，relay 以它把信封 JSON 发到
     * 主主题或死信主题（key 为 tenant_id）。
     *
     * @param factory 上面装配的 producer 工厂
     * @return Kafka 发送模板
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
     * provider=kafka 时装配消费去重器：Kafka 至少一次投递下，消费者以 eventId 落
     * inbox 表判重，保证同一事件只处理一次。
     *
     * @param jdbc inbox 表的读写通道
     * @return 事件消费去重器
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
     * 启动校验通过的标记：{@code provider} 为规范化后的取值，bean 存在即说明
     * 事件配置已在启动期校验过。
     */
    public record EventProviderValidator(String provider) {}
}
