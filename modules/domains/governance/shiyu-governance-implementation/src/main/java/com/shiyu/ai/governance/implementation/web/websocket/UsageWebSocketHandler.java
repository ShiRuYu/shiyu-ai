package com.shiyu.ai.governance.implementation.web.websocket;

import lombok.extern.slf4j.Slf4j;

import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * 用量推送的 WebSocket 处理器：连接建立时从握手携带的登录 Token 解析租户并与
 * 会话绑定，广播只投递同租户会话，禁止跨租户广播；无法解析租户的连接直接拒绝
 * （fail-closed），不登记、不接收任何事件。本通道只向客户端推送，不处理上行消息；
 * 会话关闭或传输出错时将其移除。
 *
 * <p>浏览器 WebSocket 无法设置 Authorization 请求头，Token 以握手 URL 查询参数
 * {@code token} 传入（兼容 {@code Authorization} 参数与请求头，供非浏览器客户端使用，
 * 值可带 {@code Bearer } 前缀）。租户解析委托给装配层注入的解析函数（生产实现经
 * Sa-Token 登录态反查当前操作租户），本类不直接依赖认证框架。
 */
@Slf4j
public class UsageWebSocketHandler extends TextWebSocketHandler {

    /** 会话到其绑定租户的映射；不在映射中的会话不接收任何广播。 */
    private final Map<WebSocketSession, Long> tenantBySession = new ConcurrentHashMap<>();

    /** 由登录 Token 解析当前操作租户的函数，无法解析时返回 null。 */
    private final Function<String, Long> tenantResolver;

    /**
     * 创建用量 WebSocket 处理器。
     *
     * @param tenantResolver 由登录 Token 解析租户标识的函数，无法解析时须返回
     *     {@code null}（对应连接将被拒绝），不得返回默认租户
     */
    public UsageWebSocketHandler(Function<String, Long> tenantResolver) {
        this.tenantResolver = Objects.requireNonNull(tenantResolver, "tenantResolver");
    }

    /**
     * 连接建立时解析并绑定租户：取握手 Token 反查租户，解析成功才登记会话；
     * Token 缺失、无效或登录上下文尚未建立导致租户无法解析时，以
     * POLICY_VIOLATION 关闭连接且不登记，该连接收不到任何用量事件。
     *
     * @param session 新建立的 WebSocket 会话。
     */
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Long tenantId = resolveTenant(session);
        if (tenantId == null || tenantId <= 0) {
            log.warn("WebSocket 连接被拒绝（无法解析租户）: sessionId={}", session.getId());
            try {
                session.close(CloseStatus.POLICY_VIOLATION);
            } catch (IOException | RuntimeException exception) {
                log.warn("WebSocket 拒绝连接时关闭失败: sessionId={}", session.getId(), exception);
            }
            return;
        }
        tenantBySession.put(session, tenantId);
        log.info(
                "WebSocket 连接已建立: sessionId={}, tenantId={}, 当前连接数={}",
                session.getId(),
                tenantId,
                tenantBySession.size());
    }

    /**
     * 连接关闭后移除会话，停止向其广播。
     *
     * @param session 已关闭的会话。
     * @param status 关闭状态码与原因。
     */
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        tenantBySession.remove(session);
        log.info(
                "WebSocket 连接已关闭: sessionId={}, closeCode={}, closeReason={}, 当前连接数={}",
                session.getId(),
                status == null ? null : status.getCode(),
                status == null ? null : status.getReason(),
                tenantBySession.size());
    }

    /**
     * 忽略客户端上行文本（本通道只做服务端推送），仅记录调试日志。
     *
     * @param session 发送消息的会话。
     * @param message 客户端文本消息，内容不做处理。
     */
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // 目前只做推送，不做接收消息处理
        log.debug(
                "WebSocket 收到消息: sessionId={}, payloadLength={}",
                session.getId(),
                message.getPayload().length());
    }

    /**
     * 传输出错时记录警告并移除会话，避免继续向坏连接广播。
     *
     * @param session 出错的会话。
     * @param exception 传输层异常。
     */
    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.warn("WebSocket 传输错误: sessionId={}", session.getId(), exception);
        tenantBySession.remove(session);
    }

    /**
     * 向指定租户的在线会话广播消息，其他租户与未绑定租户的会话一律不投递；
     * 租户为空时不投递给任何会话（fail-closed，不退化为全量广播）。
     *
     * @param tenantId 事件归属租户，只投递连接时绑定该租户的会话
     * @param message JSON 格式的消息
     */
    public void broadcast(Long tenantId, String message) {
        if (tenantId == null || tenantBySession.isEmpty()) {
            return;
        }
        TextMessage textMessage = new TextMessage(message);
        for (Map.Entry<WebSocketSession, Long> entry : tenantBySession.entrySet()) {
            WebSocketSession session = entry.getKey();
            if (!tenantId.equals(entry.getValue()) || !session.isOpen()) {
                continue;
            }
            try {
                session.sendMessage(textMessage);
            } catch (IOException e) {
                log.warn("WebSocket 发送消息失败: sessionId={}", session.getId(), e);
            }
        }
    }

    /** 获取当前连接数 */
    public int getActiveSessionCount() {
        return tenantBySession.size();
    }

    /**
     * 获取指定租户的当前连接数，供广播前判断该租户是否有订阅者。
     *
     * @param tenantId 租户标识，为 null 时返回 0
     * @return 绑定该租户的在线会话数
     */
    public int getActiveSessionCount(Long tenantId) {
        if (tenantId == null) {
            return 0;
        }
        int count = 0;
        for (Long bound : tenantBySession.values()) {
            if (tenantId.equals(bound)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 从握手信息提取 Token 并解析租户；解析函数抛出的运行时异常按无法解析处理，
     * 记录警告后返回 null 由调用方拒绝连接，不让异常冒泡到握手线程之外。
     *
     * @param session 新建立的 WebSocket 会话
     * @return 解析出的租户标识，无法解析时为 null
     */
    private Long resolveTenant(WebSocketSession session) {
        String token = extractToken(session);
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            return tenantResolver.apply(token.trim());
        } catch (RuntimeException exception) {
            log.warn(
                    "WebSocket 租户解析失败，按无法解析拒绝连接: sessionId={}",
                    session.getId(),
                    exception);
            return null;
        }
    }

    /**
     * 按 {@code token} 查询参数、{@code Authorization} 查询参数、Authorization
     * 请求头的顺序提取登录 Token，并剥离可选的 {@code Bearer } 前缀。
     *
     * @param session 新建立的 WebSocket 会话
     * @return Token 值，未携带时为 null
     */
    private static String extractToken(WebSocketSession session) {
        URI uri = session.getUri();
        if (uri != null && uri.getRawQuery() != null) {
            String token = queryParameter(uri.getRawQuery(), "token");
            if (token == null) {
                token = queryParameter(uri.getRawQuery(), HttpHeaders.AUTHORIZATION);
            }
            if (token != null) {
                return stripBearerPrefix(token);
            }
        }
        HttpHeaders headers = session.getHandshakeHeaders();
        List<String> authorization =
                headers == null ? null : headers.get(HttpHeaders.AUTHORIZATION);
        if (authorization != null && !authorization.isEmpty()) {
            return stripBearerPrefix(authorization.get(0));
        }
        return null;
    }

    /**
     * 从原始查询串中取指定参数的 URL 解码值，参数名大小写不敏感。
     *
     * @param rawQuery 未解码的查询串
     * @param name 参数名
     * @return 解码后的参数值，不存在或为空时为 null
     */
    private static String queryParameter(String rawQuery, String name) {
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            if (separator <= 0) {
                continue;
            }
            String key = URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8);
            if (name.equalsIgnoreCase(key)) {
                String value =
                        URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8);
                return value.isBlank() ? null : value;
            }
        }
        return null;
    }

    /**
     * 剥离 Token 值可选的 {@code Bearer } 前缀（大小写不敏感）。
     *
     * @param token 原始 Token 值，可为 null
     * @return 剥离前缀后的 Token，入参为 null 时返回 null
     */
    private static String stripBearerPrefix(String token) {
        if (token == null) {
            return null;
        }
        String trimmed = token.trim();
        if (trimmed.regionMatches(true, 0, "Bearer ", 0, "Bearer ".length())) {
            return trimmed.substring("Bearer ".length()).trim();
        }
        return trimmed;
    }
}
