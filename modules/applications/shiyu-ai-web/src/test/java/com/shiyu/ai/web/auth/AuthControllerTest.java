package com.shiyu.ai.web.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.iam.implementation.handler.LoginRateLimiter;
import com.shiyu.ai.iam.implementation.request.LoginRequest;
import com.shiyu.ai.iam.implementation.request.RefreshTokenRequest;
import com.shiyu.ai.iam.implementation.service.AuthService;
import com.shiyu.ai.iam.implementation.service.UserService;
import com.shiyu.ai.iam.implementation.vo.LoginResponseVO;
import com.shiyu.ai.iam.implementation.web.AuthController;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.contract.KnowledgeTenantProvisioning;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证认证控制器：以认证审计上下文初始化租户默认值、从请求体轮换有效 access token。
 */
@Tag("dev")
class AuthControllerTest {

    @AfterEach
    void clearUserContext() {
        UserContextHolder.clearContext();
    }

    @Test
    void initializesTenantDefaultsWithAuthenticatedAuditContext() {
        AuthService authService = mock(AuthService.class);
        UserService userService = mock(UserService.class);
        LoginRateLimiter rateLimiter = mock(LoginRateLimiter.class);
        KnowledgeTenantProvisioning knowledgeSpaceService = mock(KnowledgeTenantProvisioning.class);
        AuthController controller =
                new AuthController(authService, userService, rateLimiter, knowledgeSpaceService);

        LoginRequest request = new LoginRequest();
        request.setUsername("admin");
        request.setPassword("test-only-password");
        LoginResponseVO response = new LoginResponseVO();
        response.setId(2L);
        response.setUsername("admin");
        response.setHomeTenantId(1L);
        response.setCurrentTenantId(1L);
        response.setSwitchMode("NORMAL");
        when(rateLimiter.getClientIp()).thenReturn("127.0.0.1");
        when(rateLimiter.isAllowed("127.0.0.1")).thenReturn(true);
        when(authService.login("admin", "test-only-password", null, "127.0.0.1")).thenReturn(response);

        AtomicReference<UserContext> observedContext = new AtomicReference<>();
        doAnswer(
                        invocation -> {
                            observedContext.set(UserContextHolder.getContext());
                            return null;
                        })
                .when(knowledgeSpaceService)
                .initializeTenantDefaults(new TenantId(1L));

        Result<LoginResponseVO> result = controller.login(request);

        assertSame(response, result.getData());
        assertEquals(2L, observedContext.get().getUserId());
        assertEquals("admin", observedContext.get().getUsername());
        assertEquals(1L, observedContext.get().getCurrentTenantId());
        assertNull(UserContextHolder.getContext());
        verify(knowledgeSpaceService).initializeTenantDefaults(new TenantId(1L));
        verify(rateLimiter).reset("127.0.0.1");
    }

    @Test
    void rotatesAValidAccessTokenFromTheRequestBody() {
        AuthService authService = mock(AuthService.class);
        UserService userService = mock(UserService.class);
        LoginRateLimiter rateLimiter = mock(LoginRateLimiter.class);
        KnowledgeTenantProvisioning knowledgeSpaceService = mock(KnowledgeTenantProvisioning.class);
        AuthController controller =
                new AuthController(authService, userService, rateLimiter, knowledgeSpaceService);
        RefreshTokenRequest request = new RefreshTokenRequest();
        request.setAccessToken("old-access-token");
        when(authService.refreshToken("old-access-token")).thenReturn("new-access-token");

        Result<String> result = controller.refreshToken(request);

        assertEquals(200, result.getCode());
        assertEquals("new-access-token", result.getData());
        verify(authService).refreshToken("old-access-token");
    }
}
