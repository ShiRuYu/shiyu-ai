package com.shiyu.ai.web.interceptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.iam.implementation.api.response.AuthRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthScopeRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.iam.implementation.application.service.AuthContextService;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * 验证 ScopeData 单次请求内只加载一次：作用域、用户各查一次，每个角色最多查一次（含 null 结果也缓存）。
 */
@Tag("dev")
class ScopeDataTest {

    @Test
    void loadsEachSourceAtMostOncePerRequest() {
        AuthContextService service = mock(AuthContextService.class);
        AuthUserResponse user = new AuthUserResponse();
        user.setId(42L);
        AuthRoleResponse role = new AuthRoleResponse();
        role.setId(9L);
        when(service.user(42L)).thenReturn(user);
        when(service.scopeRoles(42L)).thenReturn(List.of(new AuthScopeRoleResponse()));
        when(service.role(9L)).thenReturn(role);
        when(service.role(10L)).thenReturn(null);
        ScopeData scopeData = new ScopeData(service, 42L);

        assertEquals(user, scopeData.user());
        assertEquals(user, scopeData.user());
        assertEquals(1, scopeData.assignments().size());
        assertEquals(1, scopeData.assignments().size());
        assertEquals(role, scopeData.role(9L));
        assertEquals(role, scopeData.role(9L));
        assertNull(scopeData.role(10L));
        assertNull(scopeData.role(10L));
        assertNull(scopeData.role(null));

        verify(service, times(1)).user(42L);
        verify(service, times(1)).scopeRoles(42L);
        verify(service, times(1)).role(9L);
        verify(service, times(1)).role(10L);
    }
}
