package com.shiyu.ai.governance.implementation.usage.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.implementation.usage.event.UsageMeasurementKafkaConsumer;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * 验证用量 Kafka 消费端装配：组装引入 event-kafka（类在 classpath）时建消费端
 * 与监听容器工厂；默认组装不引入该模块，消费端不装配。
 */
class UsageKafkaConsumerConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            UsageKafkaConsumerConfiguration.KafkaConsumerBeans.class,
                            UsageMeasurementKafkaConsumer.class)
                    .withBean(UsageGovernance.class, () -> mock(UsageGovernance.class))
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
                            assertThat(context).hasSingleBean(UsageMeasurementKafkaConsumer.class);
                            assertThat(context).hasSingleBean(ConsumerFactory.class);
                            assertThat(context)
                                    .hasSingleBean(ConcurrentKafkaListenerContainerFactory.class);
                            assertThat(context).hasSingleBean(KafkaTemplate.class);
                        });
    }


}
