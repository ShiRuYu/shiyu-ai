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

import com.shiyu.ai.common.foundation.auth.LoginHelper;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.net.URI;
import java.util.List;

/**
 * 验证治理装配：用量记录服务与可选适配器接线、WebSocket Bean 与用量端点注册、持久化配置可实例化。
 */
class GovernanceConfigurationTest {

    @SuppressWarnings("unchecked")
    private static ObjectProvider<LoginHelper> loginHelperProvider(LoginHelper loginHelper) {
        ObjectProvider<LoginHelper> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(loginHelper);
        return provider;
    }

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
        LoginHelper loginHelper = mock(LoginHelper.class);
        when(loginHelper.getTenantIdByToken("token-1")).thenReturn(1L);
        UsageWebSocketConfig configuration =
                new UsageWebSocketConfig(
                        "http://localhost:5888, http://127.0.0.1:5173",
                        loginHelperProvider(loginHelper));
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
        // 握手免全局登录过滤，改由处理器以 token 参数校验并绑定租户
        assertEquals(
                List.of("/ws/usage"),
                List.copyOf(configuration.usageWebSocketPublicPaths().publicPathPatterns()));
        // 处理器的租户解析接线到 LoginHelper：token 反查到租户才登记会话
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("session-1");
        when(session.getUri()).thenReturn(URI.create("ws://localhost/ws/usage?token=token-1"));
        when(session.getHandshakeHeaders()).thenReturn(new HttpHeaders());
        handler.afterConnectionEstablished(session);
        assertEquals(1, handler.getActiveSessionCount(1L));
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);
    }

    @Test
    void webSocketDefaultsToSameOriginWhenCorsOriginsNotConfigured() {
        UsageWebSocketConfig configuration =
                new UsageWebSocketConfig("", loginHelperProvider(null));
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
