package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 验证 DeepSeek 平台适配器的原生同步与流式执行、未配置密钥与模型工厂拒绝语义。
 */
class DeepSeekPlatformAdapterTest {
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
    void executesSynchronousChatThroughNativeHttpProvider() {
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    String response =
                            "{\"id\":\"req-1\",\"model\":\"deepseek-flash\",\"choices\":[{"
                                    + "\"message\":{\"content\":\"ok\","
                                    + "\"reasoning_content\":\"thinking\"},"
                                    + "\"finish_reason\":\"stop\"}],"
                                    + "\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2,"
                                    + "\"total_tokens\":5}}";
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });

        ChatResponse response = adapter("test-key").chat(request());

        assertTrue(response.isSuccess());
        assertEquals("COMPLETED", response.getEventType());
        assertEquals("ok", response.getContent());
        assertEquals("thinking", response.getReasoningContent());
        assertEquals("DEEPSEEK", response.getPlatform());
        assertEquals("deepseek-flash", response.getModel());
        assertEquals(3, response.getPromptTokens());
        assertEquals(2, response.getCompletionTokens());
        assertEquals(5, response.getTotalTokens());
        assertFalse(response.isEstimatedUsage());
        assertEquals("req-1", response.getProviderRequestId());
        assertEquals("stop", response.getFinishReason());
    }

    @Test
    void executesStreamingChatThroughNativeHttpProvider() {
        server.createContext(
                "/v1/chat/completions",
                exchange -> {
                    String response =
                            "data: {\"id\":\"req-2\",\"model\":\"deepseek-flash\",\"choices\":[{"
                                    + "\"delta\":{\"reasoning_content\":\"thinking\","
                                    + "\"content\":\"ok\"},\"finish_reason\":null}]}\n\n"
                                    + "data: {\"id\":\"req-2\",\"model\":\"deepseek-flash\","
                                    + "\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}],"
                                    + "\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2,"
                                    + "\"total_tokens\":5}}\n\n"
                                    + "data: [DONE]\n\n";
                    byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                    exchange.sendResponseHeaders(200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                    exchange.close();
                });

        List<ChatResponse> events = adapter("test-key").stream(request()).collectList().block();

        assertEquals(
                List.of(
                        "BLOCK_STARTED",
                        "REASONING_DELTA",
                        "DELTA",
                        "USAGE",
                        "BLOCK_COMPLETED",
                        "COMPLETED"),
                events.stream().map(ChatResponse::getEventType).toList());
        ChatResponse usage =
                events.stream()
                        .filter(event -> "USAGE".equals(event.getEventType()))
                        .findFirst()
                        .orElseThrow();
        assertEquals(3, usage.getPromptTokens());
        assertEquals(2, usage.getCompletionTokens());
        assertEquals(5, usage.getTotalTokens());
        assertEquals("req-2", usage.getProviderRequestId());
    }

    @Test
    void rejectsExecutionWhenApiKeyIsNotConfigured() {
        DeepSeekPlatformAdapter adapter = adapter("");

        assertFalse(adapter.isAvailable());
        IllegalStateException chatError =
                assertThrows(IllegalStateException.class, () -> adapter.chat(request()));
        assertEquals("DeepSeek structured provider is not configured", chatError.getMessage());
        IllegalStateException streamError =
                assertThrows(IllegalStateException.class, () -> adapter.stream(request()));
        assertEquals("DeepSeek structured provider is not configured", streamError.getMessage());
    }

    @Test
    void preservesRegisteredPlatformAndConfiguredDefaultModelName() {
        DeepSeekPlatformAdapter adapter =
                new DeepSeekPlatformAdapter(
                        "deepseek", "https://api.deepseek.com", "test-key", null, "deepseek-flash");

        assertTrue(adapter.supportsNativeChat());
        assertTrue(adapter.isAvailable());
        assertEquals("deepseek", adapter.getPlatformType());
        // 配置侧默认模型名原样保留为空，执行侧兜底模型不回写到目录读取面。
        assertNull(adapter.getDefaultModelName());
        adapter.clearCache();
    }

    @Test
    void rejectsLangChain4jModelFactoryMethods() {
        DeepSeekPlatformAdapter adapter = adapter("test-key");
        PlatformConfig config =
                new PlatformConfig(
                        "DEEPSEEK", "https://api.deepseek.com", "test-key", "deepseek-flash",
                        0.7, 1024, 3);

        assertThrows(
                UnsupportedOperationException.class, () -> adapter.getChatModel("deepseek-flash"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> adapter.getStreamingChatModel("deepseek-flash"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> adapter.createChatModel(config, "deepseek-flash"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> adapter.createStreamingChatModel(config, "deepseek-flash"));
    }

    private DeepSeekPlatformAdapter adapter(String apiKey) {
        return new DeepSeekPlatformAdapter(
                "DEEPSEEK",
                "http://127.0.0.1:" + server.getAddress().getPort(),
                apiKey,
                "deepseek-flash",
                "deepseek-flash");
    }

    private ChatRequest request() {
        return ChatRequest.builder()
                .platform("DEEPSEEK")
                .model("deepseek-flash")
                .messages(List.of(ChatMessage.text("user", "hello")))
                .build();
    }
}
