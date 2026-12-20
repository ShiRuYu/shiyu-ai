package com.shiyu.ai.common.web.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.lang.reflect.Method;
import java.util.Map;

/**
 * 验证 Result 响应体增强：traceId 写入响应体与响应头，失败 Result 标记请求
 * 属性供访问日志/审计判定，非 Result 返回类型不增强。
 */
class ResultResponseAdviceTest {

    private final ResultResponseAdvice advice = new ResultResponseAdvice();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void supportsOnlyResultReturnTypes() throws Exception {
        Method resultMethod = Fixture.class.getMethod("result");
        Method mapMethod = Fixture.class.getMethod("map");

        assertTrue(
                advice.supports(
                        new MethodParameter(resultMethod, -1),
                        MappingJackson2HttpMessageConverter.class));
        assertEquals(
                false,
                advice.supports(
                        new MethodParameter(mapMethod, -1),
                        MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void failureResultGetsTraceIdHeaderAndFailureMark() throws Exception {
        MDC.put("traceId", "trace-advice");
        MockHttpServletRequest servletRequest = new MockHttpServletRequest("POST", "/api/x");
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();
        Result<String> body = Result.fail("业务失败");
        body.setTraceId(null);

        advice.beforeBodyWrite(
                body,
                new MethodParameter(Fixture.class.getMethod("result"), -1),
                MediaType.APPLICATION_JSON,
                MappingJackson2HttpMessageConverter.class,
                new ServletServerHttpRequest(servletRequest),
                new ServletServerHttpResponse(servletResponse));

        assertEquals("trace-advice", body.getTraceId());
        assertEquals("trace-advice", servletResponse.getHeader("X-Trace-Id"));
        assertEquals(10009, servletRequest.getAttribute(WebInvokeInterceptor.RESULT_FAILURE_CODE));
        assertEquals(
                "业务失败",
                servletRequest.getAttribute(WebInvokeInterceptor.RESULT_FAILURE_MESSAGE));
    }

    @Test
    void successResultIsNotMarkedAsFailure() throws Exception {
        MDC.put("traceId", "trace-ok");
        MockHttpServletRequest servletRequest = new MockHttpServletRequest("GET", "/api/x");
        MockHttpServletResponse servletResponse = new MockHttpServletResponse();

        advice.beforeBodyWrite(
                Result.success("payload"),
                new MethodParameter(Fixture.class.getMethod("result"), -1),
                MediaType.APPLICATION_JSON,
                MappingJackson2HttpMessageConverter.class,
                new ServletServerHttpRequest(servletRequest),
                new ServletServerHttpResponse(servletResponse));

        assertNull(servletRequest.getAttribute(WebInvokeInterceptor.RESULT_FAILURE_CODE));
        assertEquals("trace-ok", servletResponse.getHeader("X-Trace-Id"));
    }

    /** 返回类型夹具。 */
    static class Fixture {

        /** Result 返回夹具。 */
        public Result<String> result() {
            return Result.success();
        }

        /** Map 返回夹具。 */
        public Map<String, Object> map() {
            return Map.of();
        }
    }
}
