package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 DeepSeek HTTP provider：仅推理内容的流式响应在完成前被拒、畸形帧或无终态事件使流失败、HTTP 错误状态与不支持的消息片段处理。
 */
class DeepSeekHttpProviderTest {
    private HttpServer server;


    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }


    @Test
    void rejectsReasoningOnlyStreamingResponseBeforeCompletion() {
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    String response =
                            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking\"},\"finish_reason\":null}]}\n\n"
                                    + "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n"
                                    + "data: [DONE]\n\n";
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });

        assertThrows(
                Exception.class,
                () -> provider().stream(request()).collectList().block());
    }


    @Test
    void failsStreamsWithMalformedFramesOrWithoutTerminalEvent() {
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    byte[] bytes = "data: {bad-json}\n\n".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        assertThrows(Exception.class, () -> provider().stream(request()).collectList().block());

        server.removeContext("/v1/chat/completions");
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    byte[] bytes =
                            "data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n"
                                    .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });
        assertThrows(Exception.class, () -> provider().stream(request()).collectList().block());
    }


    @Test
    void failsStreamingHttpStatusAndRejectsUnsupportedMessageParts() {
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    exchange.getResponseHeaders().add("Retry-After", "4");
                    exchange.sendResponseHeaders(503, 0);
                    exchange.close();
                });
        assertThrows(Exception.class, () -> provider().stream(request()).collectList().block());

        ChatRequest file =
                ChatRequest.builder()
                        .platform("DEEPSEEK")
                        .model("deepseek-v4-flash")
                        .messages(
                                List.of(
                                        new ChatMessage(
                                                "user",
                                                List.of(
                                                        new ChatMessage.ContentPart(
                                                                "file",
                                                                "x",
                                                                "file://x",
                                                                "text/plain")))))
                        .build();
        assertThrows(IllegalArgumentException.class, () -> provider().chat(file));

        ChatRequest unknown =
                ChatRequest.builder()
                        .platform("DEEPSEEK")
                        .model("deepseek-v4-flash")
                        .messages(
                                List.of(
                                        new ChatMessage(
                                                "user",
                                                List.of(
                                                        new ChatMessage.ContentPart(
                                                                "unknown", "x", null, null)))))
                        .build();
        assertThrows(IllegalArgumentException.class, () -> provider().chat(unknown));
    }


    private DeepSeekHttpProvider provider() {
        return new DeepSeekHttpProvider(
                "http://127.0.0.1:" + server.getAddress().getPort(),
                "test-key",
                "deepseek-v4-flash");
    }

    private ChatRequest request() {
        return ChatRequest.builder()
                .platform("DEEPSEEK")
                .model("deepseek-v4-flash")
                .messages(List.of(ChatMessage.text("user", "hello")))
                .build();
    }

    private static int indexOf(List<ChatResponse> events, String eventType) {
        for (int index = 0; index < events.size(); index++) {
            if (eventType.equals(events.get(index).getEventType())) return index;
        }
        return -1;
    }
}
