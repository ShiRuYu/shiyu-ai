package com.shiyu.ai.agent.implementation.event.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.shiyu.ai.agent.implementation.event.listener.AgentAuditEventDispatcher;
import com.shiyu.ai.agent.implementation.event.listener.AgentAuditKafkaConsumer;
import com.shiyu.ai.agent.implementation.event.listener.AgentEventListener;
import com.shiyu.ai.agent.implementation.event.listener.AuditEventListener;
import com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository;
import com.shiyu.ai.common.event.config.EventInfrastructureProperties;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * 验证 Agent/Audit Kafka 消费端装配：组装引入 event-kafka（类在 classpath）时
 * 建消费端与监听容器工厂；默认组装不引入该模块，消费端不装配（进程内直发）。
 */
class AgentKafkaConsumerConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            AgentKafkaConsumerConfiguration.KafkaConsumerBeans.class,
                            AgentAuditKafkaConsumer.class,
                            AgentAuditEventDispatcher.class,
                            AgentEventListener.class,
                            AuditEventListener.class)
                    .withBean(AuditLogRepository.class, () -> mock(AuditLogRepository.class))
                    .withBean(
                            EventInfrastructureProperties.class,
                            () -> {
                                EventInfrastructureProperties properties =
                                        new EventInfrastructureProperties();
                                properties.setBootstrapServers("127.0.0.1:9092");
                                properties.setTopic("shiyu.domain-events.v1");
                                properties.setDeadLetterTopic("shiyu.domain-events.v1.dlq");
                                return properties;
                            });

    @Test
    void createsKafkaConsumerWiringWhenKafkaModulePresent() {
        contextRunner
                .withPropertyValues("spring.kafka.listener.auto-startup=false")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(AgentAuditKafkaConsumer.class);
                            assertThat(context).hasSingleBean(ConsumerFactory.class);
                            assertThat(context)
                                    .hasSingleBean(ConcurrentKafkaListenerContainerFactory.class);
                            assertThat(context).hasBean("agentListenerContainerFactory");
                            assertThat(context).hasSingleBean(KafkaTemplate.class);
                        });
    }
}
