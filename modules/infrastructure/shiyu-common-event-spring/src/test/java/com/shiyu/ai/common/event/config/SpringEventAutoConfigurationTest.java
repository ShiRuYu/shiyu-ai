package com.shiyu.ai.common.event.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.outbox.PostgresOutboxEventPublisher;
import com.shiyu.ai.common.event.publisher.InProcessEventPublisher;
import com.shiyu.ai.common.event.support.EventConsumptionDeduplicator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验证 spring 事件实现装配：默认进程内直发不装配消费去重器、不要求数据库；
 * outbox 模式与显式 dedup-enabled=true 时才装配去重器（构造建 inbox 表）。
 */
class SpringEventAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(SpringEventAutoConfiguration.class));

    @Test
    void defaultInProcessModeHasNoDeduplicatorAndNeedsNoDatabase() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(DomainEventPublisher.class);
                    assertThat(context.getBean(DomainEventPublisher.class))
                            .isInstanceOf(InProcessEventPublisher.class);
                    assertThat(context).doesNotHaveBean(EventConsumptionDeduplicator.class);
                    assertThat(context).doesNotHaveBean(JdbcTemplate.class);
                });
    }

    @Test
    void outboxModeAssemblesDeduplicator() {
        contextRunner
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withPropertyValues("shiyu.infrastructure.event.outbox-enabled=true")
                .run(
                        context -> {
                            assertThat(context.getBean(DomainEventPublisher.class))
                                    .isInstanceOf(PostgresOutboxEventPublisher.class);
                            assertThat(context)
                                    .hasSingleBean(EventConsumptionDeduplicator.class);
                        });
    }

    @Test
    void explicitDedupEnabledAssemblesDeduplicatorInInProcessMode() {
        contextRunner
                .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
                .withPropertyValues("shiyu.infrastructure.event.dedup-enabled=true")
                .run(
                        context -> {
                            assertThat(context.getBean(DomainEventPublisher.class))
                                    .isInstanceOf(InProcessEventPublisher.class);
                            assertThat(context)
                                    .hasSingleBean(EventConsumptionDeduplicator.class);
                        });
    }
}
