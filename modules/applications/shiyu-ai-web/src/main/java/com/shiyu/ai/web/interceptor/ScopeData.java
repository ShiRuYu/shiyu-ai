package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.iam.implementation.api.response.AuthRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthScopeRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthTenantResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.iam.implementation.application.service.AuthContextService;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 单次请求内加载一次的作用域数据：登录用户、租户作用域各查一次，每个角色最多查一次。
 *
 * <p>旧实现里缓存校验与重载各自调 service，同一请求内同一角色最多被查 3 次、作用域
 * 最多被查 4 次；现在两条路径共用同一份加载结果。
 */
public final class ScopeData {

    private final AuthContextService authContextService;
    private final Long userId;
    private AuthUserResponse user;
    private boolean userLoaded;
    private List<AuthScopeRoleResponse> assignments;
    private boolean assignmentsLoaded;
    private final Map<Long, AuthRoleResponse> roles = new HashMap<>();

    public ScopeData(AuthContextService authContextService, Long userId) {
        this.authContextService = authContextService;
        this.userId = userId;
    }

    AuthUserResponse user() {
        if (!userLoaded) {
            user = authContextService.user(userId);
            userLoaded = true;
        }
        return user;
    }

    List<AuthScopeRoleResponse> assignments() {
        if (!assignmentsLoaded) {
            assignments = authContextService.scopeRoles(userId);
            assignmentsLoaded = true;
        }
        return assignments;
    }

    AuthRoleResponse role(Long roleId) {
        if (roleId == null) {
            return null;
        }
        if (!roles.containsKey(roleId)) {
            roles.put(roleId, authContextService.role(roleId));
        }
        return roles.get(roleId);
    }

    AuthTenantResponse tenant(Long tenantId) {
        return authContextService.tenant(tenantId);
    }

    List<Long> descendantTenantIds(TenantId tenantId) {
        return authContextService.descendantTenantIds(tenantId);
    }

    AuthRoleResponse tenantSuperRole(TenantId tenantId) {
        return authContextService.tenantSuperRole(tenantId);
    }
}
