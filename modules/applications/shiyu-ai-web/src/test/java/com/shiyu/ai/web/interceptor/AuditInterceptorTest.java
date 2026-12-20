package com.shiyu.ai.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shiyu.ai.agent.implementation.service.AuditService;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.web.auth.ClientIpResolver;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 验证审计拦截器：无认证 actor 或健康检查跳过审计、记录解析后的客户端 IP、失败 Result（HTTP 200）记 FAILED、审计存储失败被吞不影响请求。
 */
@Tag("dev")
class AuditInterceptorTest {

    @AfterEach
    void clearActorContext() {
        UserContextHolder.clearContext();
    }

    @Test
    void skipsAuditWhenRequestHasNoAuthenticatedActor() throws Exception {
        AuditService auditService = mock(AuditService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        AuditInterceptor interceptor = new AuditInterceptor(auditService, clientIpResolver);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/iam/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);

        verifyNoInteractions(auditService, clientIpResolver);
    }

    @Test
    void recordsResolvedClientIpInsteadOfTransportAddress() throws Exception {
        bindAuthenticatedActor();
        AuditService auditService = mock(AuditService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        when(clientIpResolver.currentClientIp()).thenReturn("203.0.113.7");
        AuditInterceptor interceptor = new AuditInterceptor(auditService, clientIpResolver);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/agent/agents");
        request.setRemoteAddr("192.0.2.8");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);

        verify(clientIpResolver).currentClientIp();
        verify(auditService)
                .record(
                        nullable(com.shiyu.ai.kernel.context.TenantId.class),
                        nullable(Long.class),
                        eq("203.0.113.7"),
                        eq("AGENT_GET"),
                        eq("agent"),
                        isNull(),
                        anyMap(),
                        eq("SUCCESS"),
                        isNull(),
                        anyLong());
    }

    @Test
    void skipsHealthChecksWithoutResolvingActorOrClientIp() throws Exception {
        AuditService auditService = mock(AuditService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        AuditInterceptor interceptor = new AuditInterceptor(auditService, clientIpResolver);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);

        verifyNoInteractions(auditService, clientIpResolver);
    }

    @Test
    void containsAuditStorageFailures() throws Exception {
        bindAuthenticatedActor();
        AuditService auditService = mock(AuditService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        when(clientIpResolver.currentClientIp()).thenReturn("192.0.2.10");
        doThrow(new IllegalStateException("audit store unavailable"))
                .when(auditService)
                .record(
                        nullable(com.shiyu.ai.kernel.context.TenantId.class),
                        nullable(Long.class),
                        eq("192.0.2.10"),
                        eq("API_GET"),
                        eq("api"),
                        isNull(),
                        anyMap(),
                        eq("SUCCESS"),
                        isNull(),
                        anyLong());
        AuditInterceptor interceptor = new AuditInterceptor(auditService, clientIpResolver);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/unknown");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, new Object());

        assertDoesNotThrow(
                () -> interceptor.afterCompletion(request, response, new Object(), null));
    }

    @Test
    void recordsFailedResultBodyAsFailedDespiteHttp200() throws Exception {
        bindAuthenticatedActor();
        AuditService auditService = mock(AuditService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        when(clientIpResolver.currentClientIp()).thenReturn("192.0.2.11");
        AuditInterceptor interceptor = new AuditInterceptor(auditService, clientIpResolver);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/agent/agents");
        request.setAttribute(
                com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor.RESULT_FAILURE_CODE,
                10009);
        request.setAttribute(
                com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor.RESULT_FAILURE_MESSAGE,
                "业务失败");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        interceptor.preHandle(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);

        verify(auditService)
                .record(
                        nullable(com.shiyu.ai.kernel.context.TenantId.class),
                        nullable(Long.class),
                        eq("192.0.2.11"),
                        eq("AGENT_POST"),
                        eq("agent"),
                        isNull(),
                        anyMap(),
                        eq("FAILED"),
                        eq("业务失败"),
                        anyLong());
    }

    private static void bindAuthenticatedActor() {
        UserContext context = new UserContext();
        context.setCurrentTenantId(7L);
        context.setUserId(9L);
        UserContextHolder.setContext(context);
    }
}
