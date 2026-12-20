package com.shiyu.ai.governance.implementation.web.websocket;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * 用量推送的 WebSocket 处理器：维护在线会话集合，只向客户端广播用量消息，
 * 不处理客户端上行消息；会话关闭或传输出错时将其移除。
 */
@Slf4j
public class UsageWebSocketHandler extends TextWebSocketHandler {

    /** 活跃会话集合 */
    private final Set<WebSocketSession> sessions = new CopyOnWriteArraySet<>();

    /**
     * 连接建立后登记会话，后续广播会包含它。
     *
     * @param session 新建立的 WebSocket 会话。
     */
    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info(
                "WebSocket 连接已建立: sessionPresent={}, 当前连接数={}",
                session.getId() != null,
                sessions.size());
    }

    /**
     * 连接关闭后移除会话，停止向其广播。
     *
     * @param session 已关闭的会话。
     * @param status 关闭状态码与原因。
     */
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session);
        log.info(
                "WebSocket 连接已关闭: sessionPresent={}, statusPresent={}, 当前连接数={}",
                session.getId() != null,
                status != null,
                sessions.size());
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
                "WebSocket 收到消息: sessionPresent={}, payloadLength={}",
                session.getId() != null,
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
        log.warn(
                "WebSocket 传输错误: sessionPresent={}, errorType={}, errorMessageLength={}",
                session.getId() != null,
                exception.getClass().getSimpleName(),
                exception.getMessage() == null ? 0 : exception.getMessage().length());
        sessions.remove(session);
    }

    /**
     * 向所有连接的客户端广播消息
     *
     * @param message JSON 格式的消息
     */
    public void broadcast(String message) {
        if (sessions.isEmpty()) {
            return;
        }
        TextMessage textMessage = new TextMessage(message);
        for (WebSocketSession session : sessions) {
            if (session.isOpen()) {
                try {
                    session.sendMessage(textMessage);
                } catch (IOException e) {
                    log.warn(
                            "WebSocket 发送消息失败: sessionPresent={}, errorType={},"
                                    + " errorMessageLength={}",
                            session.getId() != null,
                            e.getClass().getSimpleName(),
                            e.getMessage() == null ? 0 : e.getMessage().length());
                }
            }
        }
    }

    /** 获取当前连接数 */
    public int getActiveSessionCount() {
        return sessions.size();
    }
}
