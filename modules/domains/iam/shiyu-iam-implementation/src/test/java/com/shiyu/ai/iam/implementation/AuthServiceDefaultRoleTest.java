package com.shiyu.ai.iam.implementation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.AuthRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.service.CaptchaService;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;
import com.shiyu.ai.iam.implementation.service.impl.AuthServiceImpl;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * 验证新用户开通时显式赋予普通 user 角色而非复制引导管理员角色，并覆盖用户上下文更新被拒时开通失败。
 */
class AuthServiceDefaultRoleTest {

    @Test
    void assignsExplicitUserRoleInsteadOfCopyingBootstrapAdministratorRole() {
        AuthRepository authRepository = mock(AuthRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UserScopeRoleRepository userScopeRoleRepository = mock(UserScopeRoleRepository.class);
        TenantRoleRepository tenantRoleRepository = mock(TenantRoleRepository.class);
        TenantRepository tenantRepository = mock(TenantRepository.class);
        MenuService menuService = mock(MenuService.class);
        CaptchaService captchaService = mock(CaptchaService.class);
        VerificationCodeService verificationCodeService = mock(VerificationCodeService.class);
        AuthServiceImpl service =
                new AuthServiceImpl(
                        authRepository,
                        userRepository,
                        userScopeRoleRepository,
                        tenantRoleRepository,
                        tenantRepository,
                        menuService,
                        captchaService,
                        verificationCodeService,
                        mock(SaTokenHelper.class));

        UserBO user = new UserBO();
        user.setId(42L);
        RoleBO userRole = new RoleBO();
        userRole.setId(3L);
        userRole.setTenantId(1L);
        userRole.setCode("user");
        userRole.setName("User");
        userRole.setStatus(1);
        userRole.setDelFlag(0);
        when(userRepository.selectById(42L)).thenReturn(user);
        when(tenantRoleRepository.selectEnabledRoleByCode(new TenantId(1L), "user"))
                .thenReturn(userRole);
        when(userRepository.update(user)).thenReturn(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            assertEquals(new TenantId(1L), TenantScope.require());
            return null;
        }).when(userScopeRoleRepository).insert(org.mockito.ArgumentMatchers.any());

        TenantScope.withTenant(new TenantId(7L), () -> {
            ReflectionTestUtils.invokeMethod(service, "assignDefaultTenantScopeRole", 42L);
            assertEquals(new TenantId(7L), TenantScope.require());
            return null;
        });

        verify(userRepository, never()).selectRolesByUserId(1L);
        verify(tenantRoleRepository).selectEnabledRoleByCode(new TenantId(1L), "user");
        ArgumentCaptor<UserScopeRoleBO> assignment = ArgumentCaptor.forClass(UserScopeRoleBO.class);
        verify(userScopeRoleRepository).insert(assignment.capture());
        assertEquals(42L, assignment.getValue().getUserId());
        assertEquals(1L, assignment.getValue().getTenantId());
        assertEquals(3L, assignment.getValue().getRoleId());
    }

    @Test
    void failsProvisioningWhenUserContextUpdateIsRejected() {
        AuthRepository authRepository = mock(AuthRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UserScopeRoleRepository userScopeRoleRepository = mock(UserScopeRoleRepository.class);
        TenantRoleRepository tenantRoleRepository = mock(TenantRoleRepository.class);
        TenantRepository tenantRepository = mock(TenantRepository.class);
        MenuService menuService = mock(MenuService.class);
        CaptchaService captchaService = mock(CaptchaService.class);
        VerificationCodeService verificationCodeService = mock(VerificationCodeService.class);
        AuthServiceImpl service =
                new AuthServiceImpl(
                        authRepository,
                        userRepository,
                        userScopeRoleRepository,
                        tenantRoleRepository,
                        tenantRepository,
                        menuService,
                        captchaService,
                        verificationCodeService,
                        mock(SaTokenHelper.class));

        UserBO user = new UserBO();
        user.setId(43L);
        RoleBO userRole = new RoleBO();
        userRole.setId(3L);
        userRole.setTenantId(1L);
        userRole.setCode("user");
        userRole.setStatus(1);
        userRole.setDelFlag(0);
        when(userRepository.selectById(43L)).thenReturn(user);
        when(tenantRoleRepository.selectEnabledRoleByCode(new TenantId(1L), "user"))
                .thenReturn(userRole);
        when(userRepository.update(user)).thenReturn(false);

        assertThrows(
                IllegalStateException.class,
                () ->
                        ReflectionTestUtils.invokeMethod(
                                service, "assignDefaultTenantScopeRole", 43L));
    }
}
