package com.shiyu.ai.iam.implementation.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.application.authentication.EmailNotVerifiedException;
import com.shiyu.ai.iam.implementation.handler.LoginRateLimiter;
import com.shiyu.ai.iam.implementation.request.*;
import com.shiyu.ai.iam.implementation.service.AuthService;
import com.shiyu.ai.iam.implementation.service.UserService;
import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.vo.LoginResponseVO;
import com.shiyu.ai.iam.implementation.vo.UserVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.contract.KnowledgeTenantProvisioning;

import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 覆盖登录限流与凭据校验、邮箱未验证提示、注册与验证码限流、上下文切换和登出等认证端点的映射。
 */
class AuthControllerCoverageTest {
    private final AuthService auth = mock(AuthService.class);
    private final UserService users = mock(UserService.class);
    private final LoginRateLimiter limiter = mock(LoginRateLimiter.class);
    private final KnowledgeTenantProvisioning knowledge = mock(KnowledgeTenantProvisioning.class);
    private final AuthController controller = new AuthController(auth, users, limiter, knowledge);

    @Test
    void loginValidatesRateLimitCredentialsAndResponseBranches() {
        when(limiter.getClientIp()).thenReturn("10.0.0.1");
        LoginRequest request = new LoginRequest();
        request.setUsername(" alice ");
        request.setPassword("secret");
        when(limiter.isAllowed("10.0.0.1")).thenReturn(false);
        assertFalse(controller.login(request).isSuccess());

        when(limiter.isAllowed("10.0.0.1")).thenReturn(true);
        request.setUsername(" ");
        assertFalse(controller.login(request).isSuccess());
        request.setUsername("alice");
        request.setPassword(null);
        assertFalse(controller.login(request).isSuccess());

        request.setPassword("secret");
        when(auth.login("alice", "secret", null, "10.0.0.1")).thenReturn(null);
        assertFalse(controller.login(request).isSuccess());

        LoginResponseVO response = new LoginResponseVO();
        response.setId(9L);
        response.setUsername("alice");
        response.setCurrentTenantId(7L);
        when(auth.login("alice", "secret", null, "10.0.0.1")).thenReturn(response);
        Result<LoginResponseVO> result = controller.login(request);
        assertTrue(result.isSuccess());
        verify(limiter).reset("10.0.0.1");
        verify(knowledge).initializeTenantDefaults(new TenantId(7L));
    }

    @Test
    void loginReturnsClearMessageWhenEmailNotVerified() {
        when(limiter.getClientIp()).thenReturn("10.0.0.1");
        when(limiter.isAllowed("10.0.0.1")).thenReturn(true);
        LoginRequest request = new LoginRequest();
        request.setUsername("alice");
        request.setPassword("secret");
        when(auth.login("alice", "secret", null, "10.0.0.1"))
                .thenThrow(new EmailNotVerifiedException());
        Result<LoginResponseVO> result = controller.login(request);
        assertFalse(result.isSuccess());
        assertEquals("邮箱未验证，请先完成邮箱验证", result.getMessage());

        CodeLoginRequest codeRequest = new CodeLoginRequest();
        codeRequest.setPhone("13800000000");
        codeRequest.setCode("123456");
        when(auth.codeLogin("13800000000", "123456", null))
                .thenThrow(new EmailNotVerifiedException());
        Result<LoginResponseVO> codeResult = controller.codeLogin(codeRequest);
        assertFalse(codeResult.isSuccess());
        assertEquals("邮箱未验证，请先完成邮箱验证", codeResult.getMessage());
    }

    @Test
    void authMutationAndTokenEndpointsMapSuccessAndFailures() {
        LoginRequest login = new LoginRequest();
        login.setUsername("alice");
        login.setPassword("secret");
        login.setEmail("a@example.com");
        login.setCaptchaKey("k");
        login.setCaptcha("ok");
        login.setEmailCode("123456");
        when(limiter.getClientIp()).thenReturn("10.0.0.1");
        when(limiter.isAllowed("10.0.0.1")).thenReturn(true);
        when(auth.register("alice", "secret", "a@example.com", "k", "ok", "123456"))
                .thenReturn(new LoginResponseVO());
        assertTrue(controller.register(login).isSuccess());
        when(auth.register(anyString(), anyString(), anyString(), anyString(), anyString(),
                        anyString()))
                .thenThrow(new IllegalArgumentException("用户名已存在"));
        Result<LoginResponseVO> registerFailure = controller.register(login);
        assertFalse(registerFailure.isSuccess());
        assertEquals("用户名已存在", registerFailure.getMessage());
        assertFalse(registerFailure.getMessage().contains("alice"));

        CodeLoginRequest code = new CodeLoginRequest();
        code.setPhone("138");
        code.setCode("1234");
        code.setCaptchaKey("k");
        when(auth.codeLogin("138", "1234", "k")).thenReturn(new LoginResponseVO());
        assertTrue(controller.codeLogin(code).isSuccess());
        doThrow(new IllegalStateException("bad code"))
                .when(auth)
                .codeLogin(anyString(), anyString(), anyString());
        assertFalse(controller.codeLogin(code).isSuccess());
        doThrow(new IllegalArgumentException("phone belongs to another account"))
                .when(auth)
                .codeLogin(anyString(), anyString(), anyString());
        Result<LoginResponseVO> invalidCodeFailure = controller.codeLogin(code);
        assertFalse(invalidCodeFailure.isSuccess());
        assertEquals("验证码登录失败，请检查输入", invalidCodeFailure.getMessage());
        code.setPhone("139");
        doThrow(new IllegalStateException("database password=secret"))
                .when(auth)
                .codeLogin(anyString(), anyString(), anyString());
        Result<LoginResponseVO> safeCodeFailure = controller.codeLogin(code);
        assertFalse(safeCodeFailure.isSuccess());
        assertFalse(safeCodeFailure.getMessage().contains("secret"));

        ForgetPasswordRequest forget = new ForgetPasswordRequest();
        forget.setEmail("a@example.com");
        forget.setNewPassword("new");
        forget.setCode("1234");
        forget.setCaptchaKey("k");
        when(auth.forgetPassword("a@example.com", "new", "1234", "k")).thenReturn(true);
        assertTrue(controller.forgetPassword(forget).isSuccess());
        when(auth.forgetPassword(anyString(), anyString(), anyString(), anyString()))
                .thenThrow(new IllegalArgumentException("invalid"));
        Result<Boolean> forgetFailure = controller.forgetPassword(forget);
        assertFalse(forgetFailure.isSuccess());
        assertEquals("invalid", forgetFailure.getMessage());

        RefreshTokenRequest refresh = new RefreshTokenRequest();
        refresh.setAccessToken("old");
        when(auth.refreshToken("old")).thenReturn("new");
        assertTrue(controller.refreshToken(refresh).isSuccess());
        when(auth.refreshToken("old")).thenReturn(null);
        assertFalse(controller.refreshToken(refresh).isSuccess());
        when(auth.refreshToken("old")).thenThrow(new IllegalStateException("expired"));
        assertFalse(controller.refreshToken(refresh).isSuccess());
    }

    @Test
    void registerIsRateLimited() {
        when(limiter.getClientIp()).thenReturn("10.0.0.1");
        when(limiter.isAllowed("10.0.0.1")).thenReturn(false);
        LoginRequest request = new LoginRequest();
        request.setUsername("alice");
        request.setPassword("Secret123");
        request.setEmail("a@example.com");
        request.setCaptchaKey("k");
        request.setCaptcha("ok");
        request.setEmailCode("123456");
        Result<LoginResponseVO> result = controller.register(request);
        assertFalse(result.isSuccess());
        assertEquals("注册尝试过于频繁，请稍后再试", result.getMessage());
        verify(auth, never())
                .register(anyString(), anyString(), anyString(), anyString(), anyString(),
                        anyString());
    }

    @Test
    void sendVerificationCodeIsRateLimitedAndReportsUnconfiguredChannel() {
        when(limiter.getClientIp()).thenReturn("10.0.0.1");
        SendVerificationCodeRequest request = new SendVerificationCodeRequest();
        request.setChannel(VerificationCodeChannel.EMAIL);
        request.setRecipient("a@example.com");
        request.setCaptchaKey("k");
        request.setCaptchaCode("ok");

        when(limiter.isAllowed("10.0.0.1")).thenReturn(false);
        assertFalse(controller.sendVerificationCode(request).isSuccess());

        when(limiter.isAllowed("10.0.0.1")).thenReturn(true);
        doNothing()
                .when(auth)
                .sendVerificationCode(VerificationCodeChannel.EMAIL, "a@example.com", "k", "ok");
        assertTrue(controller.sendVerificationCode(request).isSuccess());

        // 未接通邮件 / 短信投递器时明确报“通道未配置”，而不是静默失败。
        doThrow(new IllegalStateException("verification channel not configured"))
                .when(auth)
                .sendVerificationCode(any(), anyString(), anyString(), anyString());
        Result<Boolean> unconfigured = controller.sendVerificationCode(request);
        assertFalse(unconfigured.isSuccess());
        assertEquals("验证码通道未配置，请联系管理员", unconfigured.getMessage());
    }

    @Test
    void contextEndpointsUseActorAndHandleSwitchesAndLogout() {
        ActorContext actor =
                new ActorContext(
                        new TenantId(7L), new com.shiyu.ai.kernel.context.UserId(9L), false);
        try (var ignored = mockStatic(ActorContextHttpAdapter.class)) {
            ignored.when(ActorContextHttpAdapter::currentActor).thenReturn(actor);
            ignored.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            ignored.when(ActorContextHttpAdapter::tenantId).thenReturn(7L);
            when(auth.getAuthCodesByUserId(actor, new UserId(9L)))
                    .thenReturn(List.of("agent.read"));
            assertEquals(List.of("agent.read"), controller.getAuthCodes().getData());
            when(auth.getUserTenants(actor, 9L)).thenReturn(List.of());
            assertTrue(controller.getUserTenants().isSuccess());

            SwitchRoleRequest role = new SwitchRoleRequest();
            role.setRoleId(3L);
            when(auth.switchCurrentRole(actor, 3L)).thenReturn(false);
            assertFalse(controller.switchCurrentRole(role).isSuccess());
            when(auth.switchCurrentRole(actor, 3L)).thenReturn(true);
            UserVO switchContext = new UserVO();
            switchContext.setExtInfo(
                    "{\"currentTenantId\":8,\"homeTenantId\":7,\"switchMode\":\"PARENT_SUPER_ADMIN\"}");
            when(users.detailView(actor, 9L)).thenReturn(switchContext);
            assertTrue(controller.switchCurrentRole(role).isSuccess());
            assertEquals(8L, switchContext.getCurrentTenantId());
            assertEquals(7L, switchContext.getHomeTenantId());
            assertEquals("PARENT_SUPER_ADMIN", switchContext.getSwitchMode());
            switchContext.setExtInfo("not-json");
            assertTrue(controller.switchCurrentRole(role).isSuccess());
            when(users.detailView(actor, 9L)).thenReturn(null);
            assertTrue(controller.switchCurrentRole(role).isSuccess());
            // 租户列表每次切换只查一次（此前成功路径查两次）；含上面 getUserTenants 端点一次。
            verify(auth, times(4)).getUserTenants(actor, 9L);
            // 切换已提交后租户查询故障降级为空列表，不把成功切换报成失败。
            when(auth.getUserTenants(actor, 9L))
                    .thenThrow(new IllegalStateException("db down"));
            var degraded = controller.switchCurrentRole(role);
            assertTrue(degraded.isSuccess());
            assertTrue(degraded.getData().getTenants().isEmpty());

            SwitchTenantRequest missingTenant = new SwitchTenantRequest();
            when(auth.switchCurrentTenant(actor, null)).thenReturn(false);
            assertFalse(controller.switchTenant(missingTenant).isSuccess());

            SwitchTenantRequest tenant = new SwitchTenantRequest();
            tenant.setTenantId(8L);
            when(auth.switchCurrentTenant(actor, new TenantId(8L))).thenReturn(false);
            assertFalse(controller.switchTenant(tenant).isSuccess());
            when(auth.switchCurrentTenant(actor, new TenantId(8L))).thenReturn(true);
            assertTrue(controller.switchTenant(tenant).isSuccess());

            assertTrue(controller.logout("Bearer token").isSuccess());
            verify(auth).logout("token");
            assertTrue(controller.logout("raw-token").isSuccess());
            assertTrue(controller.logout(null).isSuccess());
        }
    }

    @Test
    void mapsUnexpectedFailuresAndTenantlessLogin() {
        when(limiter.getClientIp()).thenReturn("10.0.0.2");
        when(limiter.isAllowed("10.0.0.2")).thenReturn(true);
        LoginRequest request = new LoginRequest();
        request.setUsername("alice");
        request.setPassword("secret");
        when(auth.login("alice", "secret", null, "10.0.0.2"))
                .thenThrow(new IllegalStateException("db"));
        assertFalse(controller.login(request).isSuccess());

        LoginResponseVO tenantless = new LoginResponseVO();
        tenantless.setId(9L);
        tenantless.setUsername("alice");
        reset(auth);
        when(auth.login("alice", "secret", null, "10.0.0.2")).thenReturn(tenantless);
        assertTrue(controller.login(request).isSuccess());
        verify(knowledge, never()).initializeTenantDefaults(any(TenantId.class));

        reset(auth);
        when(auth.getAuthCodesByUserId(any(), any(UserId.class)))
                .thenThrow(new IllegalStateException("lookup"));
        try (var mocked = mockStatic(ActorContextHttpAdapter.class)) {
            mocked.when(ActorContextHttpAdapter::currentActor)
                    .thenReturn(
                            new ActorContext(
                                    new TenantId(7L),
                                    new com.shiyu.ai.kernel.context.UserId(9L),
                                    false));
            mocked.when(ActorContextHttpAdapter::userId).thenReturn(9L);
            assertFalse(controller.getAuthCodes().isSuccess());
        }
        doThrow(new IllegalStateException("logout")).when(auth).logout(anyString());
        assertFalse(controller.logout("Bearer token").isSuccess());
    }
}
