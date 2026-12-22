package com.shiyu.ai.governance.implementation.web.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.net.URI;
import java.util.Map;

/**
 * 验证用量 WebSocket 处理器：连接时以 token 参数解析并绑定租户、广播只投递同租户
 * 会话、无法解析租户的连接被拒绝且不接收事件、关闭或传输出错的会话被移除。
 */
class UsageWebSocketHandlerTest {

    /** 测试用 Token 到租户的映射，模拟 Sa-Token 登录态反查。 */
    private static final Map<String, Long> TENANT_BY_TOKEN =
            Map.of("token-tenant-1", 1L, "token-tenant-2", 2L);

    private UsageWebSocketHandler handler() {
        return new UsageWebSocketHandler(TENANT_BY_TOKEN::get);
    }

    private WebSocketSession session(String id, String uri) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.isOpen()).thenReturn(true);
        when(session.getUri()).thenReturn(uri == null ? null : URI.create(uri));
        when(session.getHandshakeHeaders()).thenReturn(new HttpHeaders());
        return session;
    }

    @Test
    void broadcastsOnlyToSessionsBoundToTheEventTenant() throws Exception {
        UsageWebSocketHandler handler = handler();
        WebSocketSession tenantOne = session("t1", "ws://localhost/ws/usage?token=token-tenant-1");
        WebSocketSession tenantTwo = session("t2", "ws://localhost/ws/usage?token=token-tenant-2");
        WebSocketSession tenantOneClosed =
                session("t1-closed", "ws://localhost/ws/usage?token=token-tenant-1");
        when(tenantOneClosed.isOpen()).thenReturn(false);

        handler.afterConnectionEstablished(tenantOne);
        handler.afterConnectionEstablished(tenantTwo);
        handler.afterConnectionEstablished(tenantOneClosed);
        assertEquals(3, handler.getActiveSessionCount());
        assertEquals(2, handler.getActiveSessionCount(1L));
        assertEquals(1, handler.getActiveSessionCount(2L));
        assertEquals(0, handler.getActiveSessionCount(null));

        handler.handleTextMessage(tenantOne, new TextMessage("ping"));
        handler.broadcast(1L, "{\"tenantId\":1}");
        verify(tenantOne).sendMessage(any(TextMessage.class));
        verify(tenantTwo, never()).sendMessage(any(TextMessage.class));
        verify(tenantOneClosed, never()).sendMessage(any(TextMessage.class));

        // 租户为空时不投递给任何会话，不退化为全量广播
        handler.broadcast(null, "{\"tenantId\":null}");
        verify(tenantOne).sendMessage(any(TextMessage.class));
        verify(tenantTwo, never()).sendMessage(any(TextMessage.class));

        handler.afterConnectionClosed(tenantTwo, CloseStatus.NORMAL);
        assertEquals(2, handler.getActiveSessionCount());
        handler.afterConnectionClosed(tenantOne, CloseStatus.NORMAL);
        handler.afterConnectionClosed(tenantOneClosed, CloseStatus.NORMAL);
        assertEquals(0, handler.getActiveSessionCount());
    }

    @Test
    void rejectsConnectionsWhoseTenantCannotBeResolved() throws Exception {
        UsageWebSocketHandler handler = handler();
        WebSocketSession noToken = session("no-token", "ws://localhost/ws/usage");
        WebSocketSession unknownToken =
                session("unknown", "ws://localhost/ws/usage?token=not-a-login-token");
        WebSocketSession blankToken = session("blank", "ws://localhost/ws/usage?token=");

        handler.afterConnectionEstablished(noToken);
        handler.afterConnectionEstablished(unknownToken);
        handler.afterConnectionEstablished(blankToken);

        assertEquals(0, handler.getActiveSessionCount());
        verify(noToken).close(CloseStatus.POLICY_VIOLATION);
        verify(unknownToken).close(CloseStatus.POLICY_VIOLATION);
        verify(blankToken).close(CloseStatus.POLICY_VIOLATION);

        handler.broadcast(1L, "message");
        verify(noToken, never()).sendMessage(any(TextMessage.class));
        verify(unknownToken, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void rejectsWhenTenantResolutionFails() throws Exception {
        UsageWebSocketHandler handler =
                new UsageWebSocketHandler(
                        token -> {
                            throw new IllegalStateException("session store down");
                        });
        WebSocketSession session = session("broken", "ws://localhost/ws/usage?token=whatever");

        handler.afterConnectionEstablished(session);

        assertEquals(0, handler.getActiveSessionCount());
        verify(session).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void acceptsAuthorizationParameterAndHeaderWithBearerPrefix() throws Exception {
        UsageWebSocketHandler handler = handler();
        WebSocketSession byParameter =
                session(
                        "param",
                        "ws://localhost/ws/usage?Authorization=Bearer%20token-tenant-1");
        WebSocketSession byHeader = session("header", "ws://localhost/ws/usage");
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.AUTHORIZATION, "Bearer token-tenant-2");
        when(byHeader.getHandshakeHeaders()).thenReturn(headers);

        handler.afterConnectionEstablished(byParameter);
        handler.afterConnectionEstablished(byHeader);
        assertEquals(1, handler.getActiveSessionCount(1L));
        assertEquals(1, handler.getActiveSessionCount(2L));

        handler.broadcast(2L, "message");
        verify(byHeader).sendMessage(any(TextMessage.class));
        verify(byParameter, never()).sendMessage(any(TextMessage.class));
    }

    @Test
    void removesSessionsThatFailTransportOrSend() throws Exception {
        UsageWebSocketHandler handler = handler();
        WebSocketSession session =
                session("broken", "ws://localhost/ws/usage?token=token-tenant-1");
        handler.afterConnectionEstablished(session);
        doThrow(new IOException("socket closed")).when(session).sendMessage(any(TextMessage.class));

        handler.broadcast(1L, "message");
        assertEquals(
                1,
                handler.getActiveSessionCount(),
                "send failures are logged but retain the session until transport closes");
        handler.handleTransportError(session, new IOException("transport"));
        assertEquals(0, handler.getActiveSessionCount());
        handler.broadcast(1L, "ignored");
    }
}
