package com.shiyu.ai.common.foundation.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.time.Duration;

/** 验证 HttpClientFactory 默认/指定连接超时与非法超时拒绝。 */
class HttpClientFactoryTest {

    @Test
    void defaultClientHasTenSecondConnectTimeout() {
        assertThat(HttpClientFactory.newClient().connectTimeout())
                .contains(Duration.ofSeconds(10));
        assertThat(HttpClientFactory.builder().build().connectTimeout())
                .contains(HttpClientFactory.DEFAULT_CONNECT_TIMEOUT);
    }

    @Test
    void customConnectTimeoutIsApplied() {
        HttpClient client = HttpClientFactory.newClient(Duration.ofSeconds(2));
        assertThat(client.connectTimeout()).contains(Duration.ofSeconds(2));
    }

    @Test
    void nonPositiveTimeoutRejected() {
        assertThatThrownBy(() -> HttpClientFactory.newClient(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HttpClientFactory.builder(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
