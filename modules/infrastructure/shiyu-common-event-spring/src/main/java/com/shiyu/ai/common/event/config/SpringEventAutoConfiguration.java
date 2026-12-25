package com.shiyu.ai.common.event.config;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.outbox.PostgresOutboxEventPublisher;
import com.shiyu.ai.common.event.publisher.InProcessEventPublisher;
import com.shiyu.ai.common.event.support.EventConsumptionDeduplicator;
import com.shiyu.ai.common.event.support.JdbcEventConsumptionDeduplicator;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 默认事件实现装配（引入 shiyu-common-event-spring 即生效）：
 * {@code outbox-enabled=false} 时进程内直发，{@code true} 时 JDBC outbox
 * relay。两个发布器都以 {@link ConditionalOnMissingBean} 退让——引入
 * shiyu-common-event-kafka 时 Kafka 实现先装配，本模块不再提供发布器。
 *
 * <p>消费去重器条件装配：仅 outbox 模式或显式 {@code dedup-enabled=true} 时
 * 提供（Kafka 模式由 kafka 实现的自动配置提供）；默认进程内直发不装配去重器，
 * 不强制要求 JdbcTemplate / 数据库，也不在启动时建 inbox 表。
 */
@AutoConfiguration
@EnableConfigurationProperties(EventInfrastructureProperties.class)
public class SpringEventAutoConfiguration {

    /**
     * 启动期校验事件配置：非法 relay 参数在此直接失败，而不是拖到首次发布时。
     *
     * @param properties 事件基础设施配置，校验对象
     * @return 校验通过标记 bean
     */
    @Bean
    @ConditionalOnMissingBean(EventConfigurationValidator.class)
    public EventConfigurationValidator eventConfigurationValidator(
            EventInfrastructureProperties properties) {
        properties.validate();
        return new EventConfigurationValidator();
    }

    /**
     * 进程内直发发布器（默认）：信封直接发到 Spring 事件总线，不落库。
     *
     * @param publisher Spring 应用事件发布器
     * @return 进程内领域事件发布器
     */
    @Bean
    @ConditionalOnMissingBean(DomainEventPublisher.class)
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "outbox-enabled",
            havingValue = "false",
            matchIfMissing = true)
    public DomainEventPublisher inProcessEventPublisher(ApplicationEventPublisher publisher) {
        return new InProcessEventPublisher(publisher);
    }

    /**
     * JDBC outbox 发布器（outbox-enabled=true）：事件先随业务事务落 outbox
     * 表，再由 relay 以 OutboxRelayedEvent 投递到进程内事件总线。
     *
     * @param jdbc outbox 表读写通道
     * @param properties 事件配置，提供 relay 参数
     * @param publisher relay 投递目标
     * @return JDBC outbox 领域事件发布器
     */
    @Bean
    @ConditionalOnMissingBean(DomainEventPublisher.class)
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "outbox-enabled",
            havingValue = "true")
    public DomainEventPublisher jdbcOutboxEventPublisher(
            JdbcTemplate jdbc,
            EventInfrastructureProperties properties,
            ApplicationEventPublisher publisher) {
        return new PostgresOutboxEventPublisher(jdbc, properties, publisher);
    }

    /**
     * JDBC 消费去重器：(consumer, eventId) 落 inbox 表判重。仅 outbox 模式
     * （至少一次投递）或显式 dedup-enabled=true 时装配；默认进程内直发不装配，
     * 不要求数据库、不建表。引入 kafka 实现时由 Kafka 自动配置先装配本 bean，
     * 这里以 {@link ConditionalOnMissingBean} 退让。
     *
     * @param jdbc inbox 表读写通道
     * @return 事件消费去重器
     */
    @Bean(name = "eventConsumptionDeduplicator")
    @ConditionalOnMissingBean(EventConsumptionDeduplicator.class)
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "outbox-enabled",
            havingValue = "true")
    public EventConsumptionDeduplicator outboxEventConsumptionDeduplicator(JdbcTemplate jdbc) {
        return new JdbcEventConsumptionDeduplicator(jdbc);
    }

    /**
     * JDBC 消费去重器（显式开启路）：进程内直发模式下 dedup-enabled=true 时
     * 装配，与 outbox 路同名同类型，二选一不会重复装配。
     *
     * @param jdbc inbox 表读写通道
     * @return 事件消费去重器
     */
    @Bean(name = "eventConsumptionDeduplicator")
    @ConditionalOnMissingBean(EventConsumptionDeduplicator.class)
    @ConditionalOnProperty(
            prefix = "shiyu.infrastructure.event",
            name = "dedup-enabled",
            havingValue = "true")
    public EventConsumptionDeduplicator explicitEventConsumptionDeduplicator(
            JdbcTemplate jdbc) {
        return new JdbcEventConsumptionDeduplicator(jdbc);
    }

    /**
     * 启动校验通过标记：bean 存在即说明事件配置已在启动期校验过。
     */
    public record EventConfigurationValidator() {}
}
