package com.shiyu.ai.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.iam.implementation.api.response.AuthRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthScopeRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthTenantResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.iam.implementation.application.service.AuthContextService;
import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

/**
 * 验证 ScopeResolver 的作用域解析语义：与拆分前 UserContextInterceptor 内联实现一致。
 */
@Tag("dev")
class ScopeResolverTest {

    @Test
    void resolvesDirectAssignmentWithPersistedRole() {
        AuthContextService service = serviceWith(
                user("{\"homeTenantId\":7,\"currentTenantId\":7,\"switchMode\":\"NORMAL\","
                        + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}"),
                tenant(7L, 1),
                List.of(assignment(7L, 9L, 1)),
                role(9L, 7L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        ScopeResolution resolved = resolver.resolve(
                42L, PersistedSelectionParser.parseLenient(service.user(42L)));

        assertEquals(7L, resolved.tenantId());
        assertEquals(7L, resolved.homeTenantId());
        assertEquals("NORMAL", resolved.switchMode());
        assertEquals(9L, resolved.roleId());
        assertEquals("member", resolved.roleCode());
        assertTrue(resolved.belongs());
        assertTrue(resolved.tenantActive());
    }

    @Test
    void fallsBackToFirstActiveAssignmentTenantWithoutPersistedChoice() {
        AuthContextService service = serviceWith(
                user("{}"),
                tenant(7L, 1),
                List.of(assignment(7L, 9L, 1)),
                role(9L, 7L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        ScopeResolution resolved = resolver.resolve(42L, Map.of());

        assertEquals(7L, resolved.tenantId());
        assertEquals(7L, resolved.homeTenantId());
        assertTrue(resolved.belongs());
    }

    @Test
    void inactiveTenantResolvesToInactive() {
        AuthContextService service = serviceWith(
                user("{\"currentTenantId\":7}"),
                tenant(7L, 0),
                List.of(assignment(7L, 9L, 1)),
                role(9L, 7L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        ScopeResolution resolved = resolver.resolve(42L, Map.of("currentTenantId", 7));

        assertFalse(resolved.tenantActive());
        assertFalse(resolved.belongs());
        assertNull(resolved.roleId());
    }

    @Test
    void delegationTakesCurrentTenantSuperRole() {
        AuthContextService service = mock(AuthContextService.class);
        when(service.user(42L)).thenReturn(user("{\"homeTenantId\":10,\"currentTenantId\":20,"
                + "\"switchMode\":\"PARENT_SUPER_ADMIN\"}"));
        when(service.tenant(20L)).thenReturn(tenant(20L, 1));
        when(service.scopeRoles(42L)).thenReturn(List.of(assignment(10L, 7L, 1)));
        when(service.role(7L)).thenReturn(role(7L, 10L, "tenant_super", 1));
        when(service.descendantTenantIds(new TenantId(10L))).thenReturn(List.of(10L, 20L));
        when(service.tenantSuperRole(new TenantId(20L)))
                .thenReturn(role(8L, 20L, "tenant_super", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        ScopeResolution resolved = resolver.resolve(
                42L, PersistedSelectionParser.parseLenient(service.user(42L)));

        assertEquals("PARENT_SUPER_ADMIN", resolved.switchMode());
        assertEquals(8L, resolved.roleId());
        assertEquals("tenant_super", resolved.roleCode());
        assertTrue(resolved.belongs());
    }

    @Test
    void staleDelegationMarkerOnAssignedTenantStaysNormal() {
        AuthContextService service = serviceWith(
                user("{\"homeTenantId\":10,\"currentTenantId\":20,"
                        + "\"switchMode\":\"PARENT_SUPER_ADMIN\","
                        + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}"),
                tenant(20L, 1),
                List.of(assignment(20L, 9L, 1)),
                role(9L, 20L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        ScopeResolution resolved = resolver.resolve(
                42L, PersistedSelectionParser.parseLenient(service.user(42L)));

        assertEquals("NORMAL", resolved.switchMode());
        assertEquals(9L, resolved.roleId());
        assertTrue(resolved.belongs());
    }

    @Test
    void roleCodeMismatchResolvesNoRoleButStillBelongs() {
        AuthContextService service = serviceWith(
                user("{\"currentTenantId\":7,"
                        + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"other\"}}"),
                tenant(7L, 1),
                List.of(assignment(7L, 9L, 1)),
                role(9L, 7L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        ScopeResolution resolved = resolver.resolve(
                42L, PersistedSelectionParser.parseLenient(service.user(42L)));

        assertTrue(resolved.belongs());
        assertNull(resolved.roleId());
        assertNull(resolved.roleCode());
    }

    @Test
    void cachedContextValidOnlyWhenItMatchesResolvedScope() {
        AuthContextService service = serviceWith(
                user("{\"homeTenantId\":7,\"currentTenantId\":7,\"switchMode\":\"NORMAL\","
                        + "\"currentRole\":{\"roleId\":9,\"roleKey\":\"member\"}}"),
                tenant(7L, 1),
                List.of(assignment(7L, 9L, 1)),
                role(9L, 7L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        UserContext matching = cachedContext(7L, 7L, 9L, "member", "NORMAL");
        assertTrue(resolver.isCachedContextValid(matching));

        UserContext staleRole = cachedContext(7L, 7L, 10L, "member", "NORMAL");
        assertFalse(resolver.isCachedContextValid(staleRole));
    }

    @Test
    void cachedContextInvalidWhenPersistedSelectionUnparseable() {
        AuthContextService service = serviceWith(
                user("{not-json"),
                tenant(7L, 1),
                List.of(assignment(7L, 9L, 1)),
                role(9L, 7L, "member", 1));
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        assertFalse(resolver.isCachedContextValid(cachedContext(7L, 7L, 9L, "member", "NORMAL")));
    }

    @Test
    void nullStatusUserIsNotActive() {
        AuthContextService service = mock(AuthContextService.class);
        ScopeResolver resolver = new ScopeResolver(new ScopeData(service, 42L));

        AuthUserResponse user = new AuthUserResponse();
        user.setStatus(null);
        assertFalse(resolver.isActiveUser(user));

        user.setStatus(1);
        user.setDelFlag(1);
        assertFalse(resolver.isActiveUser(user));

        user.setDelFlag(0);
        assertTrue(resolver.isActiveUser(user));
    }

    private static UserContext cachedContext(
            Long homeTenantId, Long tenantId, Long roleId, String roleCode, String switchMode) {
        UserContext cached = new UserContext();
        cached.setUserId(42L);
        cached.setHomeTenantId(homeTenantId);
        cached.setCurrentTenantId(tenantId);
        cached.setCurrentRoleId(roleId);
        cached.setCurrentRoleCode(roleCode);
        cached.setSwitchMode(switchMode);
        return cached;
    }

    private static AuthContextService serviceWith(
            AuthUserResponse user,
            AuthTenantResponse tenant,
            List<AuthScopeRoleResponse> assignments,
            AuthRoleResponse role) {
        AuthContextService service = mock(AuthContextService.class);
        when(service.user(42L)).thenReturn(user);
        when(service.tenant(tenant.getId())).thenReturn(tenant);
        when(service.scopeRoles(42L)).thenReturn(assignments);
        if (role != null) {
            when(service.role(role.getId())).thenReturn(role);
        }
        return service;
    }

    private static AuthUserResponse user(String extInfo) {
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        user.setStatus(1);
        user.setDelFlag(0);
        user.setExtInfo(extInfo);
        return user;
    }

    private static AuthTenantResponse tenant(Long id, Integer status) {
        AuthTenantResponse tenant = new AuthTenantResponse();
        tenant.setId(id);
        tenant.setStatus(status);
        tenant.setDelFlag(0);
        return tenant;
    }

    private static AuthScopeRoleResponse assignment(Long tenantId, Long roleId, Integer status) {
        AuthScopeRoleResponse assignment = new AuthScopeRoleResponse();
        assignment.setUserId(42L);
        assignment.setTenantId(tenantId);
        assignment.setRoleId(roleId);
        assignment.setStatus(status);
        assignment.setDelFlag(0);
        return assignment;
    }

    private static AuthRoleResponse role(Long id, Long tenantId, String code, Integer status) {
        AuthRoleResponse role = new AuthRoleResponse();
        role.setId(id);
        role.setTenantId(tenantId);
        role.setCode(code);
        role.setStatus(status);
        role.setDelFlag(0);
        return role;
    }
}
