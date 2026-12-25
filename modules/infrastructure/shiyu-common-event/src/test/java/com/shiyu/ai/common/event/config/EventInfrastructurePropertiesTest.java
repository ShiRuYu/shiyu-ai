package com.shiyu.ai.common.event.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证事件基础设施配置：默认不启用 outbox、relay 抢占/退避/死信默认值合法、非正参数与租约不大于投递超时被拒。
 */
class EventInfrastructurePropertiesTest {

    @Test
    void defaultsToInProcessWithoutOutbox() {
        EventInfrastructureProperties properties = new EventInfrastructureProperties();

        assertThat(properties.isOutboxEnabled()).isFalse();
        properties.validate();
    }

    @Test
    void rejectsLeaseNotGreaterThanDeliveryTimeout() {
        EventInfrastructureProperties properties = new EventInfrastructureProperties();
        properties.setRelayLeaseSeconds(30);
        properties.setDeliveryTimeoutMs(30000);

        assertThatThrownBy(properties::validate).isInstanceOf(IllegalArgumentException.class);

        properties.setDeliveryTimeoutMs(29999);
        properties.validate();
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
