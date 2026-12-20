package com.shiyu.ai.governance.implementation.web.config;

import com.shiyu.ai.governance.implementation.web.websocket.UsageWebSocketHandler;
import com.shiyu.ai.governance.implementation.web.websocket.UsageWebSocketService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Arrays;

/**
 * 用量实时推送的 WebSocket 装配：将处理器注册到 {@code /ws/usage}，
 * 并提供广播服务 Bean（广播服务的唯一注册点）。
 */
@Configuration
@EnableWebSocket
public class UsageWebSocketConfig implements WebSocketConfigurer {

    /**
     * 允许跨域连接的来源模式，与 HTTP CORS 共用同一配置
     * {@code shiyu.web.cors.allowed-origin-patterns}（逗号分隔）；
     * 未配置时为空，此时不放行任何跨域来源，仅同源可连接。
     */
    private final String allowedOriginPatterns;

    /**
     * 创建 WebSocket 装配。
     *
     * @param allowedOriginPatterns 与 HTTP CORS 共用的跨域来源模式配置，未配置时为空
     */
    public UsageWebSocketConfig(
            @Value("${shiyu.web.cors.allowed-origin-patterns:}") String allowedOriginPatterns) {
        this.allowedOriginPatterns = allowedOriginPatterns;
    }

    /**
     * 把用量处理器注册到 {@code /ws/usage}；跨域来源按
     * {@code shiyu.web.cors.allowed-origin-patterns} 配置放行（与 HTTP CORS 同口径），
     * 未配置时不设置允许来源，Spring 默认仅同源可连接。
     *
     * @param registry WebSocket 处理器注册表。
     */
    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        WebSocketHandlerRegistration registration =
                registry.addHandler(usageWebSocketHandler(), "/ws/usage");
        String[] patterns =
                Arrays.stream(allowedOriginPatterns.split(","))
                        .map(String::trim)
                        .filter(pattern -> !pattern.isEmpty())
                        .toArray(String[]::new);
        if (patterns.length > 0) {
            registration.setAllowedOriginPatterns(patterns);
        }
    }

    /**
     * 创建用量 WebSocket 处理器（维护在线会话并执行广播）。
     *
     * @return 处理器 Bean，注册表与广播服务共用同一实例。
     */
    @Bean
    public UsageWebSocketHandler usageWebSocketHandler() {
        return new UsageWebSocketHandler();
    }

    /**
     * 创建用量广播服务：实现 {@code UsageRealtimePublisher}，把记账后的用量
     * 推给在线会话。这是广播服务的唯一 Bean 注册点。
     *
     * @param handler 在线会话的持有者与广播通道。
     * @return 广播服务 Bean。
     */
    @Bean
    public UsageWebSocketService usageWebSocketService(UsageWebSocketHandler handler) {
        return new UsageWebSocketService(handler);
    }
}
