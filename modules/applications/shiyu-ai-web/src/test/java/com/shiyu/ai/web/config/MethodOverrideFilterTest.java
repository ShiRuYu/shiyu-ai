package com.shiyu.ai.web.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证方法覆盖过滤器：POST + X-HTTP-Method-Override: DELETE 还原为 DELETE，
 * 其余组合不改写。
 */
class MethodOverrideFilterTest {

    private final MethodOverrideFilter filter = new MethodOverrideFilter();

    private String methodAfterFilter(MockHttpServletRequest request) throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (req, res) -> seen.set(((HttpServletRequest) req).getMethod()));
        return seen.get();
    }

    @Test
    void postWithDeleteOverrideHeaderBecomesDelete() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/system/user/1");
        request.addHeader("X-HTTP-Method-Override", "DELETE");
        assertThat(methodAfterFilter(request)).isEqualTo("DELETE");
    }

    @Test
    void postWithoutHeaderStaysPost() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/system/user");
        assertThat(methodAfterFilter(request)).isEqualTo("POST");
    }

    @Test
    void nonDeleteOverrideIsIgnored() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/system/user/1");
        request.addHeader("X-HTTP-Method-Override", "PUT");
        assertThat(methodAfterFilter(request)).isEqualTo("POST");
    }

    @Test
    void getWithDeleteOverrideHeaderStaysGet() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/system/user/1");
        request.addHeader("X-HTTP-Method-Override", "DELETE");
        assertThat(methodAfterFilter(request)).isEqualTo("GET");
    }
}
