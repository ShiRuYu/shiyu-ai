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
 * 验证 用量 Kafka 消费端装配 相关功能：只在事件 provider 为 kafka 时建消费端
 * 与监听容器工厂，其他 provider 下不建，不影响默认的进程内投递。
 */
class UsageKafkaConsumerConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(
                            UsageKafkaConsumerConfiguration.class,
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
    void createsKafkaConsumerWiringWhenProviderIsKafka() {
        contextRunner
                .withPropertyValues(
                        "shiyu.infrastructure.event.provider=kafka",
                        "spring.kafka.listener.auto-startup=false")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(UsageMeasurementKafkaConsumer.class);
                            assertThat(context).hasSingleBean(ConsumerFactory.class);
                            assertThat(context)
                                    .hasSingleBean(ConcurrentKafkaListenerContainerFactory.class);
                            assertThat(context).hasSingleBean(KafkaTemplate.class);
                        });
    }

    @Test
    void createsNoKafkaConsumerWiringWhenProviderIsInProcess() {
        contextRunner
                .withPropertyValues("shiyu.infrastructure.event.provider=in-process")
                .run(
                        context -> {
                            assertThat(context)
                                    .doesNotHaveBean(UsageMeasurementKafkaConsumer.class);
                            assertThat(context)
                                    .doesNotHaveBean(ConcurrentKafkaListenerContainerFactory.class);
                            assertThat(context).doesNotHaveBean(KafkaTemplate.class);
                        });
    }

    @Test
    void createsNoKafkaConsumerWiringWhenProviderIsUnset() {
        contextRunner.run(
                context -> {
                    assertThat(context).doesNotHaveBean(UsageMeasurementKafkaConsumer.class);
                    assertThat(context)
                            .doesNotHaveBean(ConcurrentKafkaListenerContainerFactory.class);
                });
    }
}
