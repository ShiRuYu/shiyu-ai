package com.shiyu.ai.model.implementation.infrastructure.preflight;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.model.contract.model.ChatErrorCode;
import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 HTTP 探活判定：OpenAI 兼容 /models 成功与凭据无效、探活路径 404 放行、
 * Ollama /api/tags 与连接拒绝。
 */
class HttpPlatformProbeTest {

    private HttpServer server(int status, AtomicReference<String> auth) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    if (auth != null) {
                        auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
                    }
                    exchange.sendResponseHeaders(status, -1);
                    exchange.close();
                });
        server.start();
        return server;
    }

    private String base(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void openAiCompatibleOkSendsBearerKey() throws IOException {
        AtomicReference<String> auth = new AtomicReference<>();
        HttpServer server = server(200, auth);
        try {
            PlatformProbeResult result =
                    HttpPlatformProbe.probeOpenAiCompatible(
                            base(server) + "/v1", "sk-test", Duration.ofSeconds(3));
            assertTrue(result.reachable());
            assertEquals("Bearer sk-test", auth.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void openAiCompatibleUnauthorizedFails() throws IOException {
        HttpServer server = server(401, null);
        try {
            PlatformProbeResult result =
                    HttpPlatformProbe.probeOpenAiCompatible(
                            base(server) + "/v1", "bad", Duration.ofSeconds(3));
            assertFalse(result.reachable());
            assertEquals(ChatErrorCode.UPSTREAM_AUTH, result.errorCode());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void openAiCompatibleProbePath404PassesThrough() throws IOException {
        HttpServer server = server(404, null);
        try {
            assertTrue(
                    HttpPlatformProbe.probeOpenAiCompatible(
                                    base(server), "sk-test", Duration.ofSeconds(3))
                            .reachable());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void ollamaTagsOkAndConnectionRefusedFails() throws IOException {
        HttpServer server = server(200, null);
        String base = base(server);
        try {
            assertTrue(HttpPlatformProbe.probeOllama(base, Duration.ofSeconds(3)).reachable());
        } finally {
            server.stop(0);
        }
        PlatformProbeResult refused =
                HttpPlatformProbe.probeOllama(base, Duration.ofSeconds(3));
        assertFalse(refused.reachable());
        assertEquals(ChatErrorCode.UPSTREAM_UNAVAILABLE, refused.errorCode());
    }
}
