package com.shiyu.ai.governance.implementation.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.governance.implementation.usage.config.UsageAutoConfiguration;
import com.shiyu.ai.governance.implementation.usage.config.BillingPricingProperties;
import com.shiyu.ai.governance.implementation.usage.persistence.UsagePersistenceConfiguration;
import com.shiyu.ai.governance.implementation.usage.port.BillingPriceProvider;
import com.shiyu.ai.governance.implementation.usage.port.repository.UsageRecordRepository;
import com.shiyu.ai.governance.implementation.usage.realtime.UsageRealtimePublisher;
import com.shiyu.ai.governance.implementation.usage.service.UsageRecordService;
import com.shiyu.ai.governance.implementation.web.config.UsageWebSocketConfig;
import com.shiyu.ai.governance.implementation.web.websocket.UsageWebSocketHandler;
import com.shiyu.ai.governance.implementation.web.websocket.UsageWebSocketService;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * 验证治理装配：用量记录服务与可选适配器接线、WebSocket Bean 与用量端点注册、持久化配置可实例化。
 */
class GovernanceConfigurationTest {

    @Test
    void wiresUsageRecordServiceWithOptionalAdapters() {
        UsageAutoConfiguration configuration = new UsageAutoConfiguration();
        UsageRecordRepository repository = mock(UsageRecordRepository.class);
        UsageRealtimePublisher publisher = mock(UsageRealtimePublisher.class);
        BillingPriceProvider pricing = mock(BillingPriceProvider.class);

        UsageRecordService service =
                configuration.usageRecordService(repository, publisher, pricing);
        assertNotNull(service);
        assertEquals(0, service.getPricingCount());
        assertSame(service, configuration.usageGovernance(service));
        assertNotNull(configuration.usageRecordService(repository, null, null));
        assertNotNull(configuration.billingPriceProvider(new BillingPricingProperties()));
    }

    @Test
    void exposesWebSocketBeansAndRegistersTheUsageEndpoint() {
        UsageWebSocketConfig configuration =
                new UsageWebSocketConfig("http://localhost:5888, http://127.0.0.1:5173");
        UsageWebSocketHandler handler = configuration.usageWebSocketHandler();
        UsageWebSocketService service = configuration.usageWebSocketService(handler);
        assertNotNull(handler);
        assertNotNull(service);

        WebSocketHandlerRegistry registry = mock(WebSocketHandlerRegistry.class);
        WebSocketHandlerRegistration registration = mock(WebSocketHandlerRegistration.class);
        doReturn(registration)
                .when(registry)
                .addHandler(any(UsageWebSocketHandler.class), any(String[].class));
        when(registration.setAllowedOriginPatterns(any(String[].class))).thenReturn(registration);
        configuration.registerWebSocketHandlers(registry);
        // 跨域来源与 HTTP CORS 共用配置，逐项放行而非任意来源
        verify(registration)
                .setAllowedOriginPatterns("http://localhost:5888", "http://127.0.0.1:5173");
    }

    @Test
    void webSocketDefaultsToSameOriginWhenCorsOriginsNotConfigured() {
        UsageWebSocketConfig configuration = new UsageWebSocketConfig("");
        WebSocketHandlerRegistry registry = mock(WebSocketHandlerRegistry.class);
        WebSocketHandlerRegistration registration = mock(WebSocketHandlerRegistration.class);
        doReturn(registration)
                .when(registry)
                .addHandler(any(UsageWebSocketHandler.class), any(String[].class));
        configuration.registerWebSocketHandlers(registry);
        // 未配置跨域来源时不放行任何来源，Spring 默认仅同源可连接
        verify(registration, never()).setAllowedOriginPatterns(any(String[].class));
    }

    @Test
    void canInstantiatePersistenceConfiguration() {
        assertNotNull(new UsagePersistenceConfiguration());
    }
}
