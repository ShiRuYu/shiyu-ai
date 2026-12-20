package com.shiyu.ai.common.web.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证客户端 IP 解析：默认不信任代理头、仅可信对端才采信转发链、取链中第一个不可信地址、无地址返回 unknown、旧构造器保持既有回退行为。
 *
 * <p>双参数构造是生产行为：只信任已配置的可信代理，默认不信任任何代理头；
 * 单参数构造保留兼容旧行为（信任全部代理头），仅供已有调用方过渡使用。
 */
class HttpClientIpResolverTest {

    private HttpServletRequest requestWith(String remoteAddr, String... headers) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn(remoteAddr);
        for (int i = 0; i + 1 < headers.length; i += 2) {
            when(request.getHeader(headers[i])).thenReturn(headers[i + 1]);
        }
        return request;
    }

    @Test
    void ignoresProxyHeadersWhenPeerIsNotTrusted() {
        HttpServletRequest request =
                requestWith(
                        "192.0.2.8",
                        "X-Forwarded-For",
                        "203.0.113.10, 198.51.100.4",
                        "X-Real-IP",
                        "203.0.113.11");

        assertEquals(
                "192.0.2.8",
                new HttpClientIpResolver(request, List.of("10.0.0.1")).currentClientIp());
    }

    @Test
    void trustsNothingByDefault() {
        HttpServletRequest request =
                requestWith("192.0.2.8", "X-Forwarded-For", "203.0.113.10");

        assertEquals("192.0.2.8", new HttpClientIpResolver(request, List.of()).currentClientIp());
    }

    @Test
    void resolvesFirstUntrustedAddressFromTrustedChain() {
        HttpServletRequest request =
                requestWith(
                        "10.0.0.1", "X-Forwarded-For", "203.0.113.10, 198.51.100.4");

        assertEquals(
                "203.0.113.10",
                new HttpClientIpResolver(request, List.of("10.0.0.1", "198.51.100.4"))
                        .currentClientIp());
    }

    @Test
    void returnsLeftmostAddressWhenWholeChainIsTrusted() {
        HttpServletRequest request =
                requestWith(
                        "10.0.0.1", "X-Forwarded-For", "203.0.113.10, 198.51.100.4");

        assertEquals(
                "203.0.113.10",
                new HttpClientIpResolver(
                                request,
                                List.of("10.0.0.1", "198.51.100.4", "203.0.113.10"))
                        .currentClientIp());
    }

    @Test
    void honorsSingleValueHeadersOnlyFromTrustedPeer() {
        HttpServletRequest untrustedPeer =
                requestWith("192.0.2.8", "X-Real-IP", "203.0.113.11");
        assertEquals(
                "192.0.2.8",
                new HttpClientIpResolver(untrustedPeer, List.of("10.0.0.1")).currentClientIp());

        HttpServletRequest trustedPeer =
                requestWith("10.0.0.1", "X-Real-IP", "203.0.113.11");
        assertEquals(
                "203.0.113.11",
                new HttpClientIpResolver(trustedPeer, List.of("10.0.0.1")).currentClientIp());
    }

    @Test
    void returnsUnknownWhenNoAddressIsAvailable() {
        HttpServletRequest request = mock(HttpServletRequest.class);

        assertEquals("unknown", new HttpClientIpResolver(request, List.of()).currentClientIp());
        assertEquals("unknown", new HttpClientIpResolver(request).currentClientIp());
    }

    @Test
    void ignoresUnknownAndBlankValuesInForwardedChain() {
        HttpServletRequest request =
                requestWith(
                        "10.0.0.1",
                        "X-Forwarded-For",
                        "unknown, 203.0.113.10, , 198.51.100.4");

        assertEquals(
                "203.0.113.10",
                new HttpClientIpResolver(request, List.of("10.0.0.1", "198.51.100.4"))
                        .currentClientIp());
    }

    @Test
    void legacyConstructorKeepsPreviousBehaviorForExistingCallers() {
        HttpServletRequest request =
                requestWith("192.0.2.8", "X-Forwarded-For", " 203.0.113.10, 198.51.100.4");

        // 单参数构造是兼容旧行为：仍信任代理头，仅供已有调用方过渡使用。
        assertEquals("203.0.113.10", new HttpClientIpResolver(request).currentClientIp());
    }

    @Test
    void legacyConstructorFallsBackThroughProxyHeadersAndRemoteAddress() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getHeader("X-Forwarded-For")).thenReturn("unknown");
        when(request.getHeader("X-Real-IP")).thenReturn(" ");
        when(request.getHeader("Proxy-Client-IP")).thenReturn(null);
        when(request.getHeader("WL-Proxy-Client-IP")).thenReturn(null);
        when(request.getRemoteAddr()).thenReturn("192.0.2.20");

        assertEquals("192.0.2.20", new HttpClientIpResolver(request).currentClientIp());
    }
}
