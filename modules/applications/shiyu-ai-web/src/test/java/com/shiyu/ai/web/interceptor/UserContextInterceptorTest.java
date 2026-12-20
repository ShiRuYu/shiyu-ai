package com.shiyu.ai.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.web.auth.ClientIpResolver;
import com.shiyu.ai.iam.implementation.api.response.AuthRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthScopeRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthTenantResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.iam.implementation.application.service.AuthContextService;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * 验证用户上下文拦截器：委托子角色须有自有 home 超级角色、过期委托标记不授权、缓存与重载路径解析一致、请求内去重、异步交接与请求结束清理 TenantScope、未认证返回 401、系统故障返回 500。
 */
@Tag("dev")
class UserContextInterceptorTest {
    private final SaTokenHelper helper = mock(SaTokenHelper.class);

    @Test
    void delegatedChildRoleRequiresAnOwnedHomeSuperRole() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setStatus(1);
        user.setDelFlag(0);
        user.setExtInfo("{\"homeTenantId\":10,\"currentTenantId\":20,"
                + "\"switchMode\":\"PARENT_SUPER_ADMIN\"}");
        AuthTenantResponse tenant = new AuthTenantResponse();
        tenant.setId(20L);
        tenant.setStatus(1);
        tenant.setDelFlag(0);
        AuthScopeRoleResponse assignment = new AuthScopeRoleResponse();
        assignment.setUserId(42L);
        assignment.setTenantId(10L);
        assignment.setRoleId(7L);
        assignment.setStatus(1);
        assignment.setDelFlag(0);
        AuthRoleResponse homeSuper = new AuthRoleResponse();
        homeSuper.setId(7L);
        homeSuper.setTenantId(10L);
        homeSuper.setCode("tenant_super");
        homeSuper.setStatus(1);
        homeSuper.setDelFlag(0);
        AuthRoleResponse childSuper = new AuthRoleResponse();
        childSuper.setId(8L);
        childSuper.setTenantId(20L);
        childSuper.setCode("tenant_super");
        childSuper.setStatus(1);
        childSuper.setDelFlag(0);
        when(authContextService.user(42L)).thenReturn(user);
        when(authContextService.tenant(20L)).thenReturn(tenant);
        when(authContextService.scopeRoles(42L)).thenReturn(java.util.List.of(assignment));
        when(authContextService.role(7L)).thenReturn(homeSuper);
        when(authContextService.descendantTenantIds(new TenantId(10L)))
                .thenReturn(java.util.List.of(10L, 20L));
        when(authContextService.tenantSuperRole(new TenantId(20L))).thenReturn(childSuper);
        UserContextInterceptor interceptor = new UserContextInterceptor(
                authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(helper.isFrameworkLogin()).thenReturn(true);
        try {
            when(helper.getCurrentUserId()).thenReturn(42L);
            when(helper.getCurrentToken()).thenReturn("token");
            assertTrue(interceptor.preHandle(request, response, new Object()));
            assertEquals("PARENT_SUPER_ADMIN", UserContextHolder.getSwitchMode());
            assertEquals(8L, UserContextHolder.getCurrentRoleId());
            interceptor.afterCompletion(request, response, new Object(), null);
            homeSuper.setTenantId(99L);
            MockHttpServletResponse denied = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request, denied, new Object()));
            assertEquals(HttpServletResponse.SC_UNAUTHORIZED, denied.getStatus());
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
    }

    @Test
    void staleDelegatedMarkerIsNotGrantedForAnOrdinaryAssignedTenant() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setStatus(1);
        user.setDelFlag(0);
        user.setExtInfo("{\"homeTenantId\":10,\"currentTenantId\":20,"
                + "\"switchMode\":\"PARENT_SUPER_ADMIN\","
                + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}");
        AuthTenantResponse tenant = new AuthTenantResponse();
        tenant.setId(20L);
        tenant.setStatus(1);
        tenant.setDelFlag(0);
        AuthScopeRoleResponse assignment = new AuthScopeRoleResponse();
        assignment.setUserId(42L);
        assignment.setTenantId(20L);
        assignment.setRoleId(9L);
        assignment.setStatus(1);
        assignment.setDelFlag(0);
        AuthRoleResponse role = new AuthRoleResponse();
        role.setId(9L);
        role.setTenantId(20L);
        role.setCode("member");
        role.setStatus(1);
        role.setDelFlag(0);
        when(authContextService.user(42L)).thenReturn(user);
        when(authContextService.tenant(20L)).thenReturn(tenant);
        when(authContextService.scopeRoles(42L)).thenReturn(java.util.List.of(assignment));
        when(authContextService.role(9L)).thenReturn(role);
        UserContextInterceptor interceptor = new UserContextInterceptor(
                authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(helper.isFrameworkLogin()).thenReturn(true);
        try {
            when(helper.getCurrentUserId()).thenReturn(42L);
            when(helper.getCurrentToken()).thenReturn("token");
            assertTrue(interceptor.preHandle(request, response, new Object()));
            assertEquals("NORMAL", UserContextHolder.getSwitchMode());
            assertFalse(UserContextHolder.getContext().isParentSuperAdminSwitch());
            interceptor.afterCompletion(request, response, new Object(), null);
            user.setStatus(0);
            MockHttpServletResponse denied = new MockHttpServletResponse();
            assertFalse(interceptor.preHandle(request, denied, new Object()));
            assertEquals(HttpServletResponse.SC_UNAUTHORIZED, denied.getStatus());
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
    }

    @Test
    void cachedAndReloadedPathsResolveScopeIdentically() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setStatus(1);
        user.setDelFlag(0);
        user.setExtInfo("{\"homeTenantId\":7,\"currentTenantId\":7,\"switchMode\":\"NORMAL\","
                + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}");
        AuthTenantResponse tenant = new AuthTenantResponse();
        tenant.setId(7L);
        tenant.setStatus(1);
        tenant.setDelFlag(0);
        AuthScopeRoleResponse assignment = new AuthScopeRoleResponse();
        assignment.setUserId(42L);
        assignment.setTenantId(7L);
        assignment.setRoleId(9L);
        assignment.setStatus(1);
        assignment.setDelFlag(0);
        AuthRoleResponse role = new AuthRoleResponse();
        role.setId(9L);
        role.setTenantId(7L);
        role.setCode("member");
        role.setStatus(1);
        role.setDelFlag(0);
        when(authContextService.user(42L)).thenReturn(user);
        when(authContextService.tenant(7L)).thenReturn(tenant);
        when(authContextService.scopeRoles(42L)).thenReturn(java.util.List.of(assignment));
        when(authContextService.role(9L)).thenReturn(role);
        UserContextInterceptor interceptor = new UserContextInterceptor(
                authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(helper.isFrameworkLogin()).thenReturn(true);
        try {
            when(helper.getCurrentUserId()).thenReturn(42L);
            when(helper.getCurrentToken()).thenReturn("token");
            // 第一次：无 Session，走重载路径。
            assertTrue(interceptor.preHandle(request, response, new Object()));
            assertEquals(7L, UserContextHolder.getContext().getCurrentTenantId());
            assertEquals(7L, UserContextHolder.getContext().getHomeTenantId());
            assertEquals(9L, UserContextHolder.getContext().getCurrentRoleId());
            assertEquals("member", UserContextHolder.getContext().getCurrentRoleCode());
            assertEquals("NORMAL", UserContextHolder.getSwitchMode());
            interceptor.afterCompletion(request, response, new Object(), null);
            // 第二次：用重载得到的同一份作用域构造缓存，走缓存路径；两条路径必须得出同一结论。
            UserContext cachedContext = new UserContext();
            cachedContext.setUserId(42L);
            cachedContext.setHomeTenantId(7L);
            cachedContext.setCurrentTenantId(7L);
            cachedContext.setCurrentRoleId(9L);
            cachedContext.setCurrentRoleCode("member");
            cachedContext.setSwitchMode("NORMAL");
            when(helper.getUserContextFromSession()).thenReturn(cachedContext);
            assertTrue(interceptor.preHandle(request, response, new Object()));
            assertEquals(7L, UserContextHolder.getContext().getCurrentTenantId());
            assertEquals(9L, UserContextHolder.getContext().getCurrentRoleId());
            assertEquals("member", UserContextHolder.getContext().getCurrentRoleCode());
            interceptor.afterCompletion(request, response, new Object(), null);
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
        // 两条路径各加载一次作用域、每个角色一次：同一请求内不再重复查。
        verify(authContextService, times(2)).scopeRoles(42L);
        verify(authContextService, times(2)).role(9L);
        verify(authContextService, times(2)).tenant(7L);
        verify(authContextService, times(2)).user(42L);
    }

    @Test
    void repeatedRoleAndScopeLookupsAreDeduplicatedWithinOneRequest() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setStatus(1);
        user.setDelFlag(0);
        user.setExtInfo("{\"homeTenantId\":7,\"currentTenantId\":7,\"switchMode\":\"NORMAL\","
                + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}");
        AuthTenantResponse tenant = new AuthTenantResponse();
        tenant.setId(7L);
        tenant.setStatus(1);
        tenant.setDelFlag(0);
        AuthScopeRoleResponse foreignAssignment = new AuthScopeRoleResponse();
        foreignAssignment.setUserId(42L);
        foreignAssignment.setTenantId(7L);
        foreignAssignment.setRoleId(10L);
        foreignAssignment.setStatus(1);
        foreignAssignment.setDelFlag(0);
        AuthScopeRoleResponse disabledAssignment = new AuthScopeRoleResponse();
        disabledAssignment.setUserId(42L);
        disabledAssignment.setTenantId(7L);
        disabledAssignment.setRoleId(11L);
        disabledAssignment.setStatus(1);
        disabledAssignment.setDelFlag(0);
        AuthScopeRoleResponse memberAssignment = new AuthScopeRoleResponse();
        memberAssignment.setUserId(42L);
        memberAssignment.setTenantId(7L);
        memberAssignment.setRoleId(9L);
        memberAssignment.setStatus(1);
        memberAssignment.setDelFlag(0);
        AuthRoleResponse foreignRole = new AuthRoleResponse();
        foreignRole.setId(10L);
        foreignRole.setTenantId(8L);
        foreignRole.setCode("other");
        foreignRole.setStatus(1);
        foreignRole.setDelFlag(0);
        AuthRoleResponse disabledRole = new AuthRoleResponse();
        disabledRole.setId(11L);
        disabledRole.setTenantId(7L);
        disabledRole.setCode("disabled");
        disabledRole.setStatus(0);
        disabledRole.setDelFlag(0);
        AuthRoleResponse memberRole = new AuthRoleResponse();
        memberRole.setId(9L);
        memberRole.setTenantId(7L);
        memberRole.setCode("member");
        memberRole.setStatus(1);
        memberRole.setDelFlag(0);
        when(authContextService.user(42L)).thenReturn(user);
        when(authContextService.tenant(7L)).thenReturn(tenant);
        when(authContextService.scopeRoles(42L))
                .thenReturn(
                        java.util.List.of(
                                foreignAssignment, disabledAssignment, memberAssignment));
        when(authContextService.role(9L)).thenReturn(memberRole);
        when(authContextService.role(10L)).thenReturn(foreignRole);
        when(authContextService.role(11L)).thenReturn(disabledRole);
        UserContextInterceptor interceptor = new UserContextInterceptor(
                authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(helper.isFrameworkLogin()).thenReturn(true);
        try {
            when(helper.getCurrentUserId()).thenReturn(42L);
            when(helper.getCurrentToken()).thenReturn("token");
            assertTrue(interceptor.preHandle(request, response, new Object()));
            assertEquals(9L, UserContextHolder.getContext().getCurrentRoleId());
            assertEquals("member", UserContextHolder.getContext().getCurrentRoleCode());
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
        // 旧实现一次请求里 scopeRoles 查 2 次、role(9L) 查 2 次；现在各查一次。
        verify(authContextService, times(1)).scopeRoles(42L);
        verify(authContextService, times(1)).role(9L);
        verify(authContextService, times(1)).role(10L);
        verify(authContextService, times(1)).role(11L);
    }

    @Test
    void skipsNonInitialDispatcherTypesBeforeUsingThreadLocalAuthentication() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        UserContextInterceptor interceptor =
                new UserContextInterceptor(authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getDispatcherType()).thenReturn(DispatcherType.ASYNC);

        assertTrue(interceptor.preHandle(request, response, new Object()));

        verifyNoInteractions(authContextService, response);
    }

    @Test
    void clearsTenantScopeAfterRequestCompletion() {
        TenantScope.set(new TenantId(42L));
        UserContextInterceptor interceptor =
                new UserContextInterceptor(
                        mock(AuthContextService.class), mock(ClientIpResolver.class), helper);

        interceptor.afterCompletion(
                mock(HttpServletRequest.class),
                mock(HttpServletResponse.class),
                new Object(),
                null);

        assertTrue(TenantScope.current().isEmpty());
    }

    @Test
    void clearsTenantScopeWhenRequestHandsOffToAsyncProcessing() {
        TenantScope.set(new TenantId(42L));
        UserContextInterceptor interceptor = new UserContextInterceptor(
                mock(AuthContextService.class), mock(ClientIpResolver.class), helper);

        interceptor.afterConcurrentHandlingStarted(
                mock(HttpServletRequest.class), mock(HttpServletResponse.class), new Object());

        assertTrue(TenantScope.current().isEmpty());
    }

    @Test
    void unauthenticatedRequestsUseHttpUnauthorizedStatus() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        UserContextInterceptor interceptor =
                new UserContextInterceptor(authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(request.getRequestURI()).thenReturn("/api/agent/agents/definitions");
        when(helper.isFrameworkLogin()).thenReturn(false);


        assertTrue(!interceptor.preHandle(request, response, new Object()));

        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, response.getStatus());
    }

    @Test
    void newRequestClearsTenantScopeLeftByPreviousAsyncRequest() throws Exception {
        UserContextInterceptor interceptor = new UserContextInterceptor(
                mock(AuthContextService.class), mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(helper.isFrameworkLogin()).thenReturn(false);
        TenantScope.set(new TenantId(99L));
        try {
            assertFalse(interceptor.preHandle(request, response, new Object()));
            assertTrue(TenantScope.current().isEmpty());
        } finally {
            TenantScope.clear();
        }
    }

    @Test
    void usesUnifiedClientIpResolverForCachedUserContext() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
        when(clientIpResolver.currentClientIp()).thenReturn("203.0.113.7");

        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setStatus(1);
        user.setDelFlag(0);
        user.setExtInfo("{\"homeTenantId\":7,\"currentTenantId\":7,\"switchMode\":\"NORMAL\",\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}");
        AuthTenantResponse tenant = new AuthTenantResponse();
        tenant.setId(7L);
        tenant.setStatus(1);
        tenant.setDelFlag(0);
        AuthScopeRoleResponse assignment = new AuthScopeRoleResponse();
        assignment.setUserId(42L);
        assignment.setTenantId(7L);
        assignment.setRoleId(9L);
        assignment.setStatus(1);
        assignment.setDelFlag(0);
        AuthRoleResponse role = new AuthRoleResponse();
        role.setId(9L);
        role.setTenantId(7L);
        role.setCode("member");
        role.setStatus(1);
        role.setDelFlag(0);
        when(authContextService.user(42L)).thenReturn(user);
        when(authContextService.tenant(7L)).thenReturn(tenant);
        when(authContextService.scopeRoles(42L)).thenReturn(java.util.List.of(assignment));
        when(authContextService.role(9L)).thenReturn(role);

        UserContext cachedContext = new UserContext();
        cachedContext.setUserId(42L);
        cachedContext.setHomeTenantId(7L);
        cachedContext.setCurrentTenantId(7L);
        cachedContext.setCurrentRoleId(9L);
        cachedContext.setCurrentRoleCode("member");
        cachedContext.setSwitchMode("NORMAL");
        UserContextInterceptor interceptor =
                new UserContextInterceptor(authContextService, clientIpResolver, helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);

        when(helper.isFrameworkLogin()).thenReturn(true);
        when(helper.getCurrentUserId()).thenReturn(42L);
        when(helper.getUserContextFromSession()).thenReturn(cachedContext);
        when(helper.getCurrentToken()).thenReturn("token");

        assertTrue(interceptor.preHandle(request, response, new Object()));

        assertEquals("203.0.113.7", cachedContext.getIpaddr());
        verify(clientIpResolver).currentClientIp();
        interceptor.afterCompletion(request, response, new Object(), null);
    }

    @Test
    void systemFailureDuringContextLoadReturns500Not401() throws Exception {
        AuthContextService authContextService = mock(AuthContextService.class);
        when(authContextService.user(42L)).thenThrow(new RuntimeException("db down"));
        UserContextInterceptor interceptor =
                new UserContextInterceptor(authContextService, mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(request.getRequestURI()).thenReturn("/api/agent/agents/definitions");
        when(helper.isFrameworkLogin()).thenReturn(true);
        when(helper.getCurrentUserId()).thenReturn(42L);
        when(helper.getCurrentToken()).thenReturn("token");
        try {
            assertFalse(interceptor.preHandle(request, response, new Object()));
            assertEquals(HttpServletResponse.SC_INTERNAL_SERVER_ERROR, response.getStatus());
            assertTrue(TenantScope.current().isEmpty());
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
    }

    @Test
    void invalidTokenDuringContextLoadReturns401() throws Exception {
        UserContextInterceptor interceptor =
                new UserContextInterceptor(
                        mock(AuthContextService.class), mock(ClientIpResolver.class), helper);
        HttpServletRequest request = mock(HttpServletRequest.class);
        MockHttpServletResponse response = new MockHttpServletResponse();
        when(request.getMethod()).thenReturn("GET");
        when(request.getDispatcherType()).thenReturn(DispatcherType.REQUEST);
        when(request.getRequestURI()).thenReturn("/api/agent/agents/definitions");
        when(helper.isFrameworkLogin()).thenReturn(true);
        when(helper.getCurrentUserId())
                .thenThrow(
                        new cn.dev33.satoken.exception.NotLoginException(
                                "invalid token",
                                "login",
                                cn.dev33.satoken.exception.NotLoginException.INVALID_TOKEN));
        try {
            assertFalse(interceptor.preHandle(request, response, new Object()));
            assertEquals(HttpServletResponse.SC_UNAUTHORIZED, response.getStatus());
        } finally {
            interceptor.afterCompletion(request, response, new Object(), null);
        }
    }
}
