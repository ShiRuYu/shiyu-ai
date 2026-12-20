package com.shiyu.ai.common.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 验证 Web 调用日志拦截器：traceId 透传/回写/防注入，以及参数脱敏（完整引号敏感值、转义引号、apiKey 命名变体、access/refresh 凭据变体均被掩码）。
 */
class WebInvokeInterceptorTest {

    private final WebInvokeInterceptor interceptor = new WebInvokeInterceptor();

    @Test
    void propagatesTraceIdHeaderAndWritesResponseHeader() throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/x");
        request.addHeader("X-Trace-Id", "trace-from-client");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        try {
            assertTrue(interceptor.preHandle(request, response, new Object()));
            assertEquals("trace-from-client", org.slf4j.MDC.get("traceId"));
            assertEquals("trace-from-client", response.getHeader("X-Trace-Id"));
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
        assertEquals(null, org.slf4j.MDC.get("traceId"));
    }

    @Test
    void rejectsMalformedTraceIdAndGeneratesFreshOne() throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/api/x");
        request.addHeader("X-Trace-Id", "bad trace\nforged-log-line");
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        try {
            interceptor.preHandle(request, response, new Object());
            String traceId = response.getHeader("X-Trace-Id");
            assertNotNull(traceId);
            assertFalse(traceId.contains("forged"));
            assertEquals(traceId, org.slf4j.MDC.get("traceId"));
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
    }

    @Test
    void masksCompleteQuotedSensitiveValues() {
        String input = "{\"password\":\"abc,def\",\"content\":\"hello world\",\"safe\":\"keep\"}";

        String sanitized = interceptor.sanitize(input);

        assertEquals("{\"password\":\"***\",\"content\":\"***\",\"safe\":\"keep\"}", sanitized);
        assertFalse(sanitized.contains("abc,def"));
        assertFalse(sanitized.contains("hello world"));
    }

    @Test
    void masksEscapedQuotesInsideSensitiveValues() {
        String input = "{\"token\":\"secret \\\"value\\\"\",\"safe\":\"keep\"}";

        String sanitized = interceptor.sanitize(input);

        assertEquals("{\"token\":\"***\",\"safe\":\"keep\"}", sanitized);
        assertFalse(sanitized.contains("secret"));
    }

    @Test
    void masksApiKeyNamingVariants() {
        String input =
                "{\"apiKey\":\"key-one\",\"api-key\":\"key-two\",\"api_key\":\"key-three\",\"safe\":\"keep\"}";

        String sanitized = interceptor.sanitize(input);

        assertEquals(
                "{\"apiKey\":\"***\",\"api-key\":\"***\",\"api_key\":\"***\",\"safe\":\"keep\"}",
                sanitized);
        assertFalse(sanitized.contains("key-one"));
        assertFalse(sanitized.contains("key-two"));
        assertFalse(sanitized.contains("key-three"));
    }

    @Test
    void masksAccessAndRefreshCredentialVariants() {
        String input =
                "{\"accessToken\":\"access-value\",\"refreshToken\":\"refresh-value\",\"clientSecret\":\"client-value\",\"safe\":\"keep\"}";

        String sanitized = interceptor.sanitize(input);

        assertEquals(
                "{\"accessToken\":\"***\",\"refreshToken\":\"***\",\"clientSecret\":\"***\",\"safe\":\"keep\"}",
                sanitized);
        assertFalse(sanitized.contains("access-value"));
        assertFalse(sanitized.contains("refresh-value"));
        assertFalse(sanitized.contains("client-value"));
    }
}
