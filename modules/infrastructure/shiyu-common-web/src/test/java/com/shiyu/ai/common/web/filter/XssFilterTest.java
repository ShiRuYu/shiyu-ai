package com.shiyu.ai.common.web.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.util.WebUtils;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 XssFilter 的放行规则：只有 excludes 配置的路径放行，GET 请求同样要过滤；
 * ASYNC dispatch 沿用初次包装不重复过滤，ERROR dispatch 拿到原始请求仍要过滤。
 */
class XssFilterTest {

    private AtomicReference<ServletRequest> captureChain() {
        return new AtomicReference<>();
    }

    private FilterChain capturingChain(AtomicReference<ServletRequest> captured) {
        return (ServletRequest request, ServletResponse response) -> captured.set(request);
    }

    /**
     * 构造容器式 FilterConfig 桩：OncePerRequestFilter 的 GenericFilterBean.init
     * 会枚举初始化参数并按 bean 属性绑定，桩必须给出参数名枚举与 ServletContext，
     * 只 stub getInitParameter 不够。
     */
    private FilterConfig filterConfig(String excludes) {
        FilterConfig config = mock(FilterConfig.class);
        when(config.getServletContext()).thenReturn(mock(ServletContext.class));
        when(config.getInitParameter("excludes")).thenReturn(excludes);
        when(config.getInitParameterNames())
                .thenReturn(
                        excludes == null
                                ? Collections.emptyEnumeration()
                                : Collections.enumeration(Collections.singletonList("excludes")));
        return config;
    }

    @Test
    void getRequestsAreFilteredNow() throws Exception {
        XssFilter filter = new XssFilter();
        filter.init(filterConfig(null));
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
        filter.init(filterConfig(null));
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
        filter.init(filterConfig("/api/public/**"));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        request.setServletPath("/api/public/login");
        request.addParameter("q", "<script>alert(1)</script>");
        AtomicReference<ServletRequest> captured = captureChain();

        filter.doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        assertSame(request, captured.get());
        assertEquals("<script>alert(1)</script>", captured.get().getParameter("q"));
    }

    @Test
    void asyncDispatchPassesThroughUnwrapped() throws Exception {
        XssFilter filter = new XssFilter();
        filter.init(filterConfig(null));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("GET");
        request.setServletPath("/search");
        request.setDispatcherType(DispatcherType.ASYNC);
        AtomicReference<ServletRequest> captured = captureChain();

        filter.doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        // 异步重派发沿用初次 dispatch 的包装，不再套一层。
        assertSame(request, captured.get());
    }

    @Test
    void errorDispatchIsFiltered() throws Exception {
        XssFilter filter = new XssFilter();
        filter.init(filterConfig(null));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("GET");
        request.setServletPath("/error");
        request.setDispatcherType(DispatcherType.ERROR);
        request.setAttribute(WebUtils.ERROR_REQUEST_URI_ATTRIBUTE, "/search");
        request.addParameter("q", "<script>alert(1)</script>");
        AtomicReference<ServletRequest> captured = captureChain();

        filter.doFilter(request, new MockHttpServletResponse(), capturingChain(captured));

        // 错误派发拿到的是未包装的原始请求，仍要净化。
        assertTrue(captured.get() instanceof XssHttpServletRequestWrapper);
        assertEquals("alert(1)", captured.get().getParameter("q"));
    }
}
