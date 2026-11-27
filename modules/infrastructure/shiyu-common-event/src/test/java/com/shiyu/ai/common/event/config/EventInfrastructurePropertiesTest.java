package com.shiyu.ai.common.event.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证 事件 Infrastructure Properties 相关功能、边界条件、异常路径和协作行为。
 */
class EventInfrastructurePropertiesTest {

    @Test
    void defaultsToInProcessAndNormalizesProvider() {
        EventInfrastructureProperties properties = new EventInfrastructureProperties();

        assertThat(properties.normalizedProvider()).isEqualTo("in-process");
        properties.setProvider(" KAFKA ");
        assertThat(properties.normalizedProvider()).isEqualTo("kafka");
    }

    @Test
    void relayClaimBackoffAndDeadLetterDefaultsArePositive() {
        EventInfrastructureProperties properties = new EventInfrastructureProperties();

        assertThat(properties.getRelayLeaseSeconds()).isEqualTo(60L);
        assertThat(properties.getRelayBackoffBaseSeconds()).isEqualTo(5L);
        assertThat(properties.getRelayBackoffMaxSeconds()).isEqualTo(300L);
        assertThat(properties.getDeadLetterMaxAttempts()).isEqualTo(3);
        properties.validate();
    }

    @Test
    void rejectsNonPositiveRelayClaimBackoffAndDeadLetterParameters() {
        EventInfrastructureProperties properties = new EventInfrastructureProperties();
        properties.setRelayLeaseSeconds(0);

        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);

        properties.setRelayLeaseSeconds(60);
        properties.setRelayBackoffBaseSeconds(0);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);

        properties.setRelayBackoffBaseSeconds(5);
        properties.setRelayBackoffMaxSeconds(0);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);

        properties.setRelayBackoffMaxSeconds(300);
        properties.setDeadLetterMaxAttempts(0);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);
    }
}
