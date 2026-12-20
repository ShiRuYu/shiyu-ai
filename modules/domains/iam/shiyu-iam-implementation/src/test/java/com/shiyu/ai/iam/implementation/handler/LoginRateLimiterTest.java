package com.shiyu.ai.iam.implementation.handler;

import static org.junit.jupiter.api.Assertions.*;

import com.shiyu.ai.common.web.auth.HttpClientIpResolver;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Queue;

/**
 * 验证登录限流五次尝试后锁定、重置后恢复，并覆盖经传输适配器与各级代理头解析客户端 IP 及过期条目清理。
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
        limiter.destroy();
    }

    @Test
    void resolvesClientIpThroughInjectedTransportAdapter() {
        LoginRateLimiter limiter = new LoginRateLimiter(() -> "203.0.113.42");

        assertEquals("203.0.113.42", limiter.getClientIp());

        limiter.destroy();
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
        limiter.destroy();
        requestLimiter.destroy();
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
        requestLimiter.init();
        requestLimiter.destroy();
    }

    @Test
    void usesRealIpWhenForwardedHeadersAreUnavailable() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Real-IP", "203.0.113.11");
        request.setRemoteAddr("192.0.2.8");

        LoginRateLimiter requestLimiter =
                new LoginRateLimiter(new HttpClientIpResolver(request, List.of("192.0.2.8")));

        assertEquals("203.0.113.11", requestLimiter.getClientIp());
        requestLimiter.destroy();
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
        limiter.destroy();
    }

    @Test
    void cleansExpiredLocksAndWindowEntriesWithoutRemovingLiveEntries() throws Exception {
        LoginRateLimiter limiter = new LoginRateLimiter();
        Field attemptsField = LoginRateLimiter.class.getDeclaredField("attempts");
        attemptsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> attempts = (Map<String, Object>) attemptsField.get(limiter);
        Class<?> entryType =
                Class.forName(
                        "com.shiyu.ai.iam.implementation.handler.LoginRateLimiter$RateLimitEntry");
        Field lockedUntil = entryType.getDeclaredField("lockedUntil");
        lockedUntil.setAccessible(true);
        Field queue = entryType.getDeclaredField("attempts");
        queue.setAccessible(true);
        var entryConstructor = entryType.getDeclaredConstructor();
        entryConstructor.setAccessible(true);

        Object expiredLock = entryConstructor.newInstance();
        lockedUntil.setLong(expiredLock, 1L);
        attempts.put("expired-lock", expiredLock);
        Object staleWindow = entryConstructor.newInstance();
        @SuppressWarnings("unchecked")
        Queue<Long> stale = (Queue<Long>) queue.get(staleWindow);
        stale.add(1L);
        attempts.put("stale-window", staleWindow);
        Object live = entryConstructor.newInstance();
        @SuppressWarnings("unchecked")
        Queue<Long> liveAttempts = (Queue<Long>) queue.get(live);
        liveAttempts.add(System.currentTimeMillis());
        lockedUntil.setLong(live, 0L);
        attempts.put("live", live);

        Method cleanup = LoginRateLimiter.class.getDeclaredMethod("cleanupExpiredEntries");
        cleanup.setAccessible(true);
        cleanup.invoke(limiter);
        assertFalse(attempts.containsKey("expired-lock"));
        assertFalse(attempts.containsKey("stale-window"));
        assertTrue(attempts.containsKey("live"));
        limiter.destroy();
    }
}
