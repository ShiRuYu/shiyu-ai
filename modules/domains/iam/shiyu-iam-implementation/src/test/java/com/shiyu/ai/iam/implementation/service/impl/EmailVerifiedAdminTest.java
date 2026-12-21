package com.shiyu.ai.iam.implementation.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBOToUserDOMapperImpl;
import com.shiyu.ai.iam.implementation.port.repository.RoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.request.UserRequest;
import com.shiyu.ai.iam.implementation.request.UserRequestToUserBOMapperImpl;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

/**
 * 验证管理员路径的邮箱验证标记默认值：建号默认 NULL（grandfather，可直接登录），
 * 更新不传保持原值、显式传值才改，重置密码不碰标记；并验证生成的 MapStruct
 * 映射确实会搬运 emailVerified 字段（生成类在 target 下，编译时重建）。
 */
class EmailVerifiedAdminTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(7), new UserId(11), false);

    @Test
    void adminCreateLeavesEmailVerifiedNull() {
        UserRepository users = mock(UserRepository.class);
        UserServiceImpl service = newService(users);
        UserRequest request = new UserRequest();
        request.setUsername("new");
        request.setPassword("Secret123");
        ArgumentCaptor<UserBO> inserted = ArgumentCaptor.forClass(UserBO.class);
        when(users.insert(inserted.capture()))
                .thenAnswer(
                        invocation -> {
                            UserBO value = invocation.getArgument(0);
                            value.setId(21L);
                            return value;
                        });

        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            stubRequestConversion(mapper);
            when(users.selectById(21L)).thenReturn(user(21L, "new", null));
            assertNotNull(service.createUser(ACTOR, request, new Long[] {30L}, 7L));
        }
        assertNull(inserted.getValue().getEmailVerified());
    }

    @Test
    void adminCreateKeepsExplicitEmailVerified() {
        UserRepository users = mock(UserRepository.class);
        UserServiceImpl service = newService(users);
        UserRequest request = new UserRequest();
        request.setUsername("new");
        request.setPassword("Secret123");
        request.setEmailVerified(Boolean.FALSE);
        ArgumentCaptor<UserBO> inserted = ArgumentCaptor.forClass(UserBO.class);
        when(users.insert(inserted.capture()))
                .thenAnswer(
                        invocation -> {
                            UserBO value = invocation.getArgument(0);
                            value.setId(21L);
                            return value;
                        });

        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            stubRequestConversion(mapper);
            when(users.selectById(21L)).thenReturn(user(21L, "new", null));
            assertNotNull(service.createUser(ACTOR, request, new Long[] {30L}, 7L));
        }
        assertEquals(Boolean.FALSE, inserted.getValue().getEmailVerified());
    }

    @Test
    void adminUpdateKeepsExistingWhenNotSpecified() {
        UserRepository users = mock(UserRepository.class);
        UserServiceImpl service = newService(users);
        UserBO existing = user(20L, "alice", Boolean.TRUE);
        when(users.isUserInScope(20L, new TenantId(7L))).thenReturn(true);
        when(users.selectById(20L)).thenReturn(existing);
        ArgumentCaptor<UserBO> updated = ArgumentCaptor.forClass(UserBO.class);
        when(users.update(updated.capture())).thenReturn(true);
        UserRequest request = new UserRequest();
        request.setUsername("alice");

        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            stubRequestConversion(mapper);
            assertTrue(service.updateUser(ACTOR, 20L, request, null, 7L));
        }
        assertEquals(Boolean.TRUE, updated.getValue().getEmailVerified());
    }

    @Test
    void adminUpdateAppliesExplicitEmailVerified() {
        UserRepository users = mock(UserRepository.class);
        UserServiceImpl service = newService(users);
        UserBO existing = user(20L, "alice", Boolean.TRUE);
        when(users.isUserInScope(20L, new TenantId(7L))).thenReturn(true);
        when(users.selectById(20L)).thenReturn(existing);
        ArgumentCaptor<UserBO> updated = ArgumentCaptor.forClass(UserBO.class);
        when(users.update(updated.capture())).thenReturn(true);
        UserRequest request = new UserRequest();
        request.setUsername("alice");
        request.setEmailVerified(Boolean.FALSE);

        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            stubRequestConversion(mapper);
            assertTrue(service.updateUser(ACTOR, 20L, request, null, 7L));
        }
        assertEquals(Boolean.FALSE, updated.getValue().getEmailVerified());
    }

    @Test
    void adminResetPasswordKeepsEmailVerified() {
        UserRepository users = mock(UserRepository.class);
        UserServiceImpl service = newService(users);
        UserBO existing = user(11L, "self", Boolean.FALSE);
        when(users.isUserInScope(11L, new TenantId(7L))).thenReturn(true);
        when(users.selectById(11L)).thenReturn(existing);
        ArgumentCaptor<UserBO> updated = ArgumentCaptor.forClass(UserBO.class);
        when(users.update(updated.capture())).thenReturn(true);

        assertNotNull(service.resetUserPassword(ACTOR, 11L, "NextPass123"));
        assertEquals(Boolean.FALSE, updated.getValue().getEmailVerified());
    }

    @Test
    void realMapperCopiesEmailVerified() {
        // 直接实例化生成的 MapStruct 映射类，不走 MapstructUtils.convert
        //（它要从 Spring 容器里拿 Converter Bean，单元测试里没有容器）。
        // UserBO→UserVO 不在这里实例化：UserBOToUserVOMapperImpl 的构造器要从
        // Spring 取嵌套的角色映射器；但生成源码里它同样有 setEmailVerified
        //（UserBOToUserVOMapperImpl.java:40/76），映射本身已验证。
        UserRequest request = new UserRequest();
        request.setUsername("new");
        request.setEmailVerified(Boolean.TRUE);
        assertEquals(
                Boolean.TRUE,
                new UserRequestToUserBOMapperImpl().convert(request).getEmailVerified());

        UserBO bo = new UserBO();
        bo.setUsername("alice");
        bo.setEmailVerified(Boolean.FALSE);
        assertEquals(
                Boolean.FALSE, new UserBOToUserDOMapperImpl().convert(bo).getEmailVerified());
    }

    private UserServiceImpl newService(UserRepository users) {
        RoleRepository roles = mock(RoleRepository.class);
        when(roles.isRoleOwnedByTenant(30L, new TenantId(7L))).thenReturn(true);
        return new UserServiceImpl(
                users,
                roles,
                mock(UserScopeRoleRepository.class),
                mock(TenantRepository.class),
                mock(TenantRoleRepository.class),
                mock(MenuService.class), mock(SaTokenHelper.class));
    }

    /**
     * 按真实映射的行为桩接 UserRequest→UserBO：只搬运本次用到的字段。
     * 真实映射本身由 realMapperCopiesEmailVerified 覆盖。
     */
    private void stubRequestConversion(MockedStatic<MapstructUtils> mapper) {
        mapper.when(() -> MapstructUtils.convert(any(UserRequest.class), eq(UserBO.class)))
                .thenAnswer(
                        invocation -> {
                            UserRequest request = invocation.getArgument(0);
                            UserBO value = new UserBO();
                            value.setUsername(request.getUsername());
                            value.setPassword(request.getPassword());
                            value.setEmailVerified(request.getEmailVerified());
                            return value;
                        });
    }

    private static UserBO user(Long id, String username, Boolean emailVerified) {
        UserBO value = new UserBO();
        value.setId(id);
        value.setUsername(username);
        value.setPassword("encoded");
        value.setStatus(1);
        value.setEmailVerified(emailVerified);
        return value;
    }
}
