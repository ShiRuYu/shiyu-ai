package com.shiyu.ai.common.web.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 XssFilter 的放行规则：只有 excludes 配置的路径放行，GET 请求同样要过滤。
 */
class XssFilterTest {

    private AtomicReference<ServletRequest> captureChain() {
        return new AtomicReference<>();
    }

    private FilterChain capturingChain(AtomicReference<ServletRequest> captured) {
        return (ServletRequest request, ServletResponse response) -> captured.set(request);
    }

    @Test
    void getRequestsAreFilteredNow() throws Exception {
        XssFilter filter = new XssFilter();
        filter.init(mock(FilterConfig.class));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("GET");
        request.setServletPath("/search");
        request.addParameter("q", "<script>alert(1)</script>");
        AtomicReference<ServletRequest> captured = captureChain();

        filter.doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        assertTrue(captured.get() instanceof XssHttpServletRequestWrapper);
        assertEquals("alert(1)", captured.get().getParameter("q"));
    }

    @Test
    void postRequestsAreFiltered() throws Exception {
        XssFilter filter = new XssFilter();
        filter.init(mock(FilterConfig.class));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setServletPath("/api/submit");
        request.addParameter("comment", "<b>hi</b>");
        AtomicReference<ServletRequest> captured = captureChain();

        filter.doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        assertTrue(captured.get() instanceof XssHttpServletRequestWrapper);
        assertEquals("hi", captured.get().getParameter("comment"));
    }

    @Test
    void excludedUrlsPassThroughUnwrapped() throws Exception {
        XssFilter filter = new XssFilter();
        FilterConfig config = mock(FilterConfig.class);
        when(config.getInitParameter("excludes")).thenReturn("/api/public/**");
        filter.init(config);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setServletPath("/api/public/login");
        request.addParameter("q", "<script>alert(1)</script>");
        AtomicReference<ServletRequest> captured = captureChain();

        filter.doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        assertSame(request, captured.get());
        assertEquals("<script>alert(1)</script>", captured.get().getParameter("q"));
    }
}
