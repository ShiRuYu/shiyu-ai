package com.shiyu.ai.common.web.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.WebUtils;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 RepeatableFilter 只包装 JSON 请求、超限直接 413 拒绝不进下游，
 * 且 ASYNC/ERROR dispatch 不重复包装。
 */
class RepeatableFilterTest {

    private FilterChain capturingChain(AtomicReference<ServletRequest> captured) {
        return (ServletRequest request, ServletResponse response) -> captured.set(request);
    }

    private MockHttpServletRequest jsonRequest(String body) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setRequestURI("/api/submit");
        request.setContentType(MediaType.APPLICATION_JSON_VALUE);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Test
    void jsonRequestsAreWrappedRepeatably() throws Exception {
        AtomicReference<ServletRequest> captured = new AtomicReference<>();

        new RepeatableFilter()
                .doFilter(
                        jsonRequest("{\"name\":\"x\"}"),
                        new MockHttpServletResponse(),
                        capturingChain(captured));

        assertTrue(captured.get() instanceof RepeatedlyRequestWrapper);
        assertEquals(
                "{\"name\":\"x\"}",
                new String(captured.get().getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(
                "{\"name\":\"x\"}",
                new String(captured.get().getInputStream().readAllBytes(), StandardCharsets.UTF_8));
    }

    @Test
    void nonJsonRequestsPassThroughUnwrapped() throws Exception {
        MockHttpServletRequest request = jsonRequest("plain");
        request.setContentType(MediaType.TEXT_PLAIN_VALUE);
        AtomicReference<ServletRequest> captured = new AtomicReference<>();

        new RepeatableFilter()
                .doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        assertSame(request, captured.get());
    }

    @Test
    void staticResourceRequestsPassThroughUnwrapped() throws Exception {
        MockHttpServletRequest request = jsonRequest("{}");
        request.setRequestURI("/assets/app.js");
        AtomicReference<ServletRequest> captured = new AtomicReference<>();

        new RepeatableFilter()
                .doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        assertSame(request, captured.get());
    }

    @Test
    void oversizedJsonBodyIsRejectedWith413() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<ServletRequest> captured = new AtomicReference<>();

        new RepeatableFilter(4)
                .doFilter(
                        jsonRequest("{\"name\":\"too-long\"}"),
                        response,
                        capturingChain(captured));

        assertEquals(413, response.getStatus());
        assertNull(captured.get());
    }

    @Test
    void asyncAndErrorDispatchPassThroughUnwrapped() throws Exception {
        for (DispatcherType dispatcherType :
                new DispatcherType[] {DispatcherType.ASYNC, DispatcherType.ERROR}) {
            MockHttpServletRequest request = jsonRequest("{}");
            request.setDispatcherType(dispatcherType);
            if (dispatcherType == DispatcherType.ERROR) {
                request.setAttribute(WebUtils.ERROR_REQUEST_URI_ATTRIBUTE, "/api/submit");
            }
            AtomicReference<ServletRequest> captured = new AtomicReference<>();

            new RepeatableFilter()
                    .doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

            assertSame(request, captured.get(), dispatcherType.name());
        }
    }
}
