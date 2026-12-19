package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext;

import java.util.Objects;

/**
 * 作用域解析出的生效作用域：缓存校验路径与持久层重载路径共用同一份解析结果。
 *
 * <p>由 {@link ScopeResolver} 产生；解析规则见该类的类注释。
 */
public record ScopeResolution(
        Long tenantId,
        Long homeTenantId,
        String switchMode,
        Long switchFromTenantId,
        Long roleId,
        String roleCode,
        boolean belongs,
        boolean tenantActive) {

    static ScopeResolution inactiveTenant(Long tenantId, Long homeTenantId) {
        return new ScopeResolution(
                tenantId,
                homeTenantId,
                LoginContext.SwitchMode.NORMAL.name(),
                null,
                null,
                null,
                false,
                false);
    }

    /** 把解析结果写回用户上下文（重载路径用）。 */
    void applyTo(UserContext userContext) {
        userContext.setCurrentTenantId(tenantId);
        userContext.setHomeTenantId(homeTenantId);
        userContext.setSwitchMode(switchMode);
        userContext.setSwitchFromTenantId(switchFromTenantId);
        userContext.setCurrentRoleId(roleId);
        userContext.setCurrentRoleCode(roleCode);
    }

    /** 缓存路径用：解析结果与 Session 缓存的每一项都一致，缓存才可信。 */
    boolean matches(UserContext cached) {
        return tenantActive
                && belongs
                && Objects.equals(tenantId, cached.getCurrentTenantId())
                && Objects.equals(homeTenantId, cached.getHomeTenantId())
                && Objects.equals(switchMode, cached.getSwitchMode())
                && Objects.equals(switchFromTenantId, cached.getSwitchFromTenantId())
                && Objects.equals(roleId, cached.getCurrentRoleId())
                && Objects.equals(roleCode, cached.getCurrentRoleCode());
    }
}
