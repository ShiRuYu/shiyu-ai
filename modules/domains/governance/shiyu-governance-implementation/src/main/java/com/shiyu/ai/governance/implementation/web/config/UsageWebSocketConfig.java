package com.shiyu.ai.governance.implementation.web.config;

import com.shiyu.ai.common.foundation.auth.LoginHelper;
import com.shiyu.ai.common.web.config.WebPublicPathContributor;
import com.shiyu.ai.governance.implementation.web.websocket.UsageWebSocketHandler;
import com.shiyu.ai.governance.implementation.web.websocket.UsageWebSocketService;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

import java.util.Arrays;
import java.util.List;

/**
 * 用量实时推送的 WebSocket 装配：将处理器注册到 {@code /ws/usage}，
 * 并提供广播服务 Bean（广播服务的唯一注册点）。连接时由处理器经登录态
 * （握手 token 参数，Sa-Token）解析租户并绑定会话，广播只发同租户。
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
     * 登录态租户解析的提供者：完整应用中由 IAM 的 Sa-Token 实现提供；
     * 缺失时解析恒为 null，处理器拒绝全部连接（fail-closed），不退化为匿名广播。
     */
    private final ObjectProvider<LoginHelper> loginHelperProvider;

    /**
     * 创建 WebSocket 装配。
     *
     * @param allowedOriginPatterns 与 HTTP CORS 共用的跨域来源模式配置，未配置时为空
     * @param loginHelperProvider 登录态反查入口的提供者，用于连接时由 Token 解析租户
     */
    public UsageWebSocketConfig(
            @Value("${shiyu.web.cors.allowed-origin-patterns:}") String allowedOriginPatterns,
            ObjectProvider<LoginHelper> loginHelperProvider) {
        this.allowedOriginPatterns = allowedOriginPatterns;
        this.loginHelperProvider = loginHelperProvider;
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
     * 创建用量 WebSocket 处理器（连接时绑定租户、只向同租户广播）。
     * 租户解析经 {@link LoginHelper#getTenantIdByToken(String)} 反查 Sa-Token
     * 登录态的当前操作租户；无登录实现 Bean 时解析恒为 null，全部连接被拒绝。
     *
     * @return 处理器 Bean，注册表与广播服务共用同一实例。
     */
    @Bean
    public UsageWebSocketHandler usageWebSocketHandler() {
        return new UsageWebSocketHandler(
                token -> {
                    LoginHelper loginHelper = loginHelperProvider.getIfAvailable();
                    return loginHelper == null ? null : loginHelper.getTenantIdByToken(token);
                });
    }

    /**
     * 创建用量广播服务：实现 {@code UsageRealtimePublisher}，把记账后的用量
     * 只推给归属租户的在线会话。这是广播服务的唯一 Bean 注册点。
     *
     * @param handler 在线会话的持有者与按租户广播通道。
     * @return 广播服务 Bean。
     */
    @Bean
    public UsageWebSocketService usageWebSocketService(UsageWebSocketHandler handler) {
        return new UsageWebSocketService(handler);
    }

    /**
     * 声明 {@code /ws/usage} 为免全局登录过滤的路径：浏览器 WebSocket 无法设置
     * Authorization 请求头，Token 改以握手查询参数传入，全局过滤器按请求头
     * 校验会把合法握手一并拦下；改由处理器在连接时校验 Token 并解析租户，
     * 无法解析的连接直接拒绝（fail-closed），不登记、不接收事件。
     *
     * @return 仅含用量 WebSocket 握手路径的公开路径贡献者。
     */
    @Bean
    public WebPublicPathContributor usageWebSocketPublicPaths() {
        return () -> List.of("/ws/usage");
    }
}
