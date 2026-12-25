package com.shiyu.ai.iam.implementation.handler;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.common.web.auth.HttpClientIpResolver;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;

/**
 * 验证登录限流五次尝试后锁定、重置后恢复，并覆盖经传输适配器与各级代理头解析客户端 IP 及计数底座共享。
 */
class LoginRateLimiterTest {
    @Test
    void allowsFiveAttemptsThenLocksAndResetOpensWindow() {
        LoginRateLimiter limiter = new LoginRateLimiter();
        for (int i = 0; i < 5; i++) assertTrue(limiter.isAllowed("10.0.0.1"));
        assertFalse(limiter.isAllowed("10.0.0.1"));
        assertTrue(limiter.isAllowed("10.0.0.2"));
        limiter.reset("10.0.0.1");
        assertTrue(limiter.isAllowed("10.0.0.1"));
    }

    @Test
    void resolvesClientIpThroughInjectedTransportAdapter() {
        LoginRateLimiter limiter = new LoginRateLimiter(() -> "203.0.113.42");

        assertEquals("203.0.113.42", limiter.getClientIp());

    }

    @Test
    void resolvesForwardedClientIpAndUnknownWithoutRequest() {
        LoginRateLimiter limiter = new LoginRateLimiter();
        assertEquals("unknown", limiter.getClientIp());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", " 192.0.2.1, 192.0.2.2");
        // 直连方 127.0.0.1 是可信代理才采信代理头；沿链从右向左找第一个
        // 不可信地址作为客户端 IP（192.0.2.2），而不是旧行为的取最左端。
        LoginRateLimiter requestLimiter =
                new LoginRateLimiter(new HttpClientIpResolver(request, List.of("127.0.0.1")));
        assertEquals("192.0.2.2", requestLimiter.getClientIp());
    }

    @Test
    void fallsBackAcrossProxyHeadersAndHandlesUnknownValues() {
        LoginRateLimiter limiter = new LoginRateLimiter();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "unknown");
        request.addHeader("Proxy-Client-IP", "unknown");
        request.addHeader("WL-Proxy-Client-IP", "198.51.100.7");
        request.setRemoteAddr("192.0.2.8");
        LoginRateLimiter requestLimiter =
                new LoginRateLimiter(new HttpClientIpResolver(request, List.of("192.0.2.8")));
        assertEquals("198.51.100.7", requestLimiter.getClientIp());
        request.removeHeader("WL-Proxy-Client-IP");
        assertEquals("192.0.2.8", requestLimiter.getClientIp());
    }

    @Test
    void usesRealIpWhenForwardedHeadersAreUnavailable() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", "203.0.113.11");
        request.setRemoteAddr("192.0.2.8");

        LoginRateLimiter requestLimiter =
                new LoginRateLimiter(new HttpClientIpResolver(request, List.of("192.0.2.8")));

        assertEquals("203.0.113.11", requestLimiter.getClientIp());
    }

    @Test
    void fallsBackAcrossEmptyProxyHeadersBeforeUsingRemoteAddress() {
        LoginRateLimiter limiter = new LoginRateLimiter();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Forwarded-For", "");
        request.addHeader("Proxy-Client-IP", "");
        request.addHeader("WL-Proxy-Client-IP", "");
        request.setRemoteAddr("198.51.100.9");
        assertEquals(
                "198.51.100.9",
                new LoginRateLimiter(new HttpClientIpResolver(request, List.of("198.51.100.9")))
                        .getClientIp());
    }

    @Test
    void countsThroughSharedRateLimitStore() {
        // 计数底座下沉 RateLimitStore：两个限流器共用同一底座时计数与封禁共享，
        // 与 Redis provider 下跨实例共享同一语义（本地底座仅单实例）。
        com.shiyu.ai.common.storage.rate.LocalRateLimitStore store =
                new com.shiyu.ai.common.storage.rate.LocalRateLimitStore();
        LoginRateLimiter first = new LoginRateLimiter(() -> "10.0.0.9", store);
        LoginRateLimiter second = new LoginRateLimiter(() -> "10.0.0.9", store);
        for (int i = 0; i < 5; i++) assertTrue(first.isAllowed("10.0.0.9"));
        assertFalse(second.isAllowed("10.0.0.9"));
        second.reset("10.0.0.9");
        assertTrue(first.isAllowed("10.0.0.9"));
        store.cleanupExpired();
    }
}
