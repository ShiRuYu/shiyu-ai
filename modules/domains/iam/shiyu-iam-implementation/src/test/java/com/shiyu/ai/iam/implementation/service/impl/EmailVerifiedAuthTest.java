package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.utils.PasswordUtils;
import com.shiyu.ai.iam.implementation.application.authentication.EmailNotVerifiedException;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.AuthRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.service.CaptchaService;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.iam.implementation.vo.LoginResponseVO;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

/**
 * 验证邮箱验证标记的三态登录门禁：NULL=老账号 grandfather 放行，TRUE 放行，
 * FALSE 拒绝并抛明确异常；注册与找回密码凭邮箱验证码成功后置 TRUE。
 */
class EmailVerifiedAuthTest {

    private final AuthRepository auth = mock(AuthRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UserScopeRoleRepository assignments = mock(UserScopeRoleRepository.class);
    private final TenantRoleRepository tenantRoles = mock(TenantRoleRepository.class);
    private final TenantRepository tenants = mock(TenantRepository.class);
    private final MenuService menus = mock(MenuService.class);
    private final CaptchaService captcha = mock(CaptchaService.class);
    private final VerificationCodeService verificationCodes = mock(VerificationCodeService.class);
    private final SaTokenHelper saTokenHelper = mock(SaTokenHelper.class);
    private final AuthServiceImpl service =
            new AuthServiceImpl(
                    auth, users, assignments, tenantRoles, tenants, menus, captcha,
                    verificationCodes, saTokenHelper);

    @Test
    void loginRejectsExplicitlyUnverifiedEmail() {
        UserBO user = user(20L, "alice", "secret", 1, Boolean.FALSE);
        when(users.selectActiveUserByUsername("alice")).thenReturn(user);

        assertThrows(
                EmailNotVerifiedException.class, () -> service.login("alice", "secret"));
    }

    @Test
    void loginAllowsGrandfatheredNullEmail() {
        UserBO user = user(20L, "alice", "secret", 1, null);
        stubSuccessfulLogin(user);
        helper("token-null");
        LoginResponseVO response = service.login("alice", "secret");
        assertNotNull(response);
        assertEquals("token-null", response.getAccessToken());
    }

    @Test
    void loginAllowsVerifiedEmail() {
        UserBO user = user(20L, "alice", "secret", 1, Boolean.TRUE);
        stubSuccessfulLogin(user);
        helper("token-true");
        LoginResponseVO response = service.login("alice", "secret");
        assertNotNull(response);
        assertEquals("token-true", response.getAccessToken());
    }

    @Test
    void codeLoginRejectsExplicitlyUnverifiedEmail() {
        when(verificationCodes.verifyCode(VerificationCodeChannel.SMS, "13800000000", "123456"))
                .thenReturn(true);
        UserBO user = user(22L, "13800000000", "unused", 1, Boolean.FALSE);
        when(users.selectByUsername("13800000000")).thenReturn(user);

        assertThrows(
                EmailNotVerifiedException.class,
                () -> service.codeLogin("13800000000", "123456", "key"));
    }

    @Test
    void registerMarksEmailVerified() {
        RoleBO defaultRole = role(3L, 1L, "user", "User");
        UserBO registered = user(21L, "new-user", "Secret123", 1, null);
        when(users.selectByUsername("new-user")).thenReturn(null);
        ArgumentCaptor<UserBO> inserted = ArgumentCaptor.forClass(UserBO.class);
        doAnswer(
                        invocation -> {
                            UserBO value = invocation.getArgument(0);
                            value.setId(21L);
                            return value;
                        })
                .when(users)
                .insert(inserted.capture());
        when(users.selectById(21L)).thenReturn(registered);
        when(tenantRoles.selectEnabledRoleByCode(new TenantId(1L), "user"))
                .thenReturn(defaultRole);
        when(users.update(any(UserBO.class))).thenReturn(true);
        when(users.selectActiveUserByUsername("new-user")).thenReturn(registered);
        when(users.selectRolesByUserId(21L)).thenReturn(List.of(defaultRole));
        when(assignments.selectByUserId(21L)).thenReturn(List.of(assignment(21L, 1L, 3L)));
        when(tenantRoles.selectTenantById(new TenantId(1L)))
                .thenReturn(tenant(1L, "default", "Default"));
        when(tenantRoles.selectRoleById(3L)).thenReturn(defaultRole);
        when(captcha.validateCaptcha("k", "ok")).thenReturn(true);
        when(verificationCodes.isChannelConfigured(VerificationCodeChannel.EMAIL))
                .thenReturn(true);
        when(verificationCodes.verifyCode(
                        VerificationCodeChannel.EMAIL, "new@test.local", "123456"))
                .thenReturn(true);
        helper("registered-token");
        LoginResponseVO response =
                service.register("new-user", "Secret123", "new@test.local", "k", "ok", "123456");
        assertNotNull(response);
        assertEquals("registered-token", response.getAccessToken());
        assertEquals(Boolean.TRUE, inserted.getValue().getEmailVerified());
    }


    @Test
    void registerWithoutEmailChannelAllowsUsernamePasswordOnly() {
        RoleBO defaultRole = role(3L, 1L, "user", "User");
        UserBO registered = user(21L, "relaxed-user", "Secret123", 1, null);
        when(users.selectByUsername("relaxed-user")).thenReturn(null);
        ArgumentCaptor<UserBO> inserted = ArgumentCaptor.forClass(UserBO.class);
        doAnswer(invocation -> { UserBO v = invocation.getArgument(0); v.setId(21L); return v; })
                .when(users).insert(inserted.capture());
        when(users.selectById(21L)).thenReturn(registered);
        when(tenantRoles.selectEnabledRoleByCode(new TenantId(1L), "user")).thenReturn(defaultRole);
        when(users.update(any(UserBO.class))).thenReturn(true);
        when(users.selectActiveUserByUsername("relaxed-user")).thenReturn(registered);
        when(users.selectRolesByUserId(21L)).thenReturn(List.of(defaultRole));
        when(assignments.selectByUserId(21L)).thenReturn(List.of(assignment(21L, 1L, 3L)));
        when(tenantRoles.selectTenantById(new TenantId(1L))).thenReturn(tenant(1L, "default", "Default"));
        when(tenantRoles.selectRoleById(3L)).thenReturn(defaultRole);
        when(captcha.validateCaptcha("k", "ok")).thenReturn(true);
        when(verificationCodes.isChannelConfigured(VerificationCodeChannel.EMAIL)).thenReturn(false);
        helper("relaxed-token");
        LoginResponseVO response = service.register("relaxed-user", "Secret123", null, "k", "ok", null);
        assertNotNull(response);
        assertEquals("relaxed-token", response.getAccessToken());
        assertNull(inserted.getValue().getEmail());
        assertNull(inserted.getValue().getEmailVerified());
    }

    @Test
    void forgetPasswordMarksEmailVerified() {
        UserBO user = user(20L, "alice", "secret", 1, Boolean.FALSE);
        user.setEmail("a@b.test");
        when(verificationCodes.verifyCode(VerificationCodeChannel.EMAIL, "a@b.test", "ok"))
                .thenReturn(true);
        when(users.selectByEmail("a@b.test")).thenReturn(user);
        ArgumentCaptor<UserBO> updated = ArgumentCaptor.forClass(UserBO.class);
        when(users.update(updated.capture())).thenReturn(true);
        assertTrue(service.forgetPassword("a@b.test", "NewPass123", "ok", "captcha"));
        assertEquals(Boolean.TRUE, updated.getValue().getEmailVerified());
    }

    /** 与 registersAndCodeLogsInWithDefaultScopeRole 同款成功登录脚手架，只换账号。 */
    private void stubSuccessfulLogin(UserBO account) {
        RoleBO defaultRole = role(3L, 1L, "user", "User");
        when(users.selectActiveUserByUsername(account.getUsername())).thenReturn(account);
        when(users.selectRolesByUserId(account.getId())).thenReturn(List.of(defaultRole));
        when(assignments.selectByUserId(account.getId()))
                .thenReturn(List.of(assignment(account.getId(), 1L, 3L)));
        when(tenantRoles.selectTenantById(new TenantId(1L)))
                .thenReturn(tenant(1L, "default", "Default"));
        when(tenantRoles.selectRoleById(3L)).thenReturn(defaultRole);
        when(users.update(any(UserBO.class))).thenReturn(true);
    }

    private SaTokenHelper helper(String token) {
        when(saTokenHelper.loginWithKickout(any())).thenReturn(token);
        when(saTokenHelper.getTokenTimeout()).thenReturn(7200L);
        return saTokenHelper;
    }

    private static UserBO user(
            Long id, String username, String password, int status, Boolean emailVerified) {
        UserBO value = new UserBO();
        value.setId(id);
        value.setUsername(username);
        value.setPassword(PasswordUtils.encode(password));
        value.setStatus(status);
        value.setEmailVerified(emailVerified);
        return value;
    }

    private static RoleBO role(Long id, Long tenantId, String code, String name) {
        RoleBO value = new RoleBO();
        value.setId(id);
        value.setTenantId(tenantId);
        value.setCode(code);
        value.setName(name);
        value.setStatus(1);
        value.setDelFlag(0);
        return value;
    }

    private static TenantBO tenant(Long id, String code, String name) {
        TenantBO value = new TenantBO();
        value.setId(id);
        value.setCode(code);
        value.setName(name);
        value.setStatus(1);
        value.setDelFlag(0);
        return value;
    }

    private static UserScopeRoleBO assignment(Long userId, Long tenantId, Long roleId) {
        UserScopeRoleBO value = new UserScopeRoleBO();
        value.setUserId(userId);
        value.setTenantId(tenantId);
        value.setRoleId(roleId);
        value.setStatus(1);
        value.setDelFlag(0);
        return value;
    }
}
