package com.shiyu.ai.common.event.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.outbox.KafkaOutboxEventPublisher;
import com.shiyu.ai.common.event.support.EventConsumptionDeduplicator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验证 Kafka 事件实现装配：引入 event-kafka 后 Kafka 发布器优先于 spring
 * 实现，且消费去重器随 Kafka 模式装配（即使 outbox-enabled=false，
 * spring 实现的条件装配覆盖不到该模式），只装配一份。
 */
class KafkaEventAutoConfigurationTest {

    @Test
    void kafkaModeAssemblesPublisherAndDeduplicator() {
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                KafkaEventAutoConfiguration.class,
                                SpringEventAutoConfiguration.class))
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withPropertyValues("shiyu.infrastructure.event.outbox-enabled=false")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(DomainEventPublisher.class);
                            assertThat(context.getBean(DomainEventPublisher.class))
                                    .isInstanceOf(KafkaOutboxEventPublisher.class);
                            assertThat(context)
                                    .hasSingleBean(EventConsumptionDeduplicator.class);
                        });
    }
}
