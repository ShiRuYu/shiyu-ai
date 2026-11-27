package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.iam.implementation.api.response.AuthRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthScopeRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthTenantResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 租户 / 角色 / 委派校验的唯一可信实现。
 *
 * <p>Session 缓存路径与持久层重载路径都调它，前者把解析结果与缓存比对，后者把解析
 * 结果写入新的上下文；两条路径不再各自维护一套校验副本。
 */
public final class ScopeResolver {

    private final ScopeData scopeData;

    public ScopeResolver(ScopeData scopeData) {
        this.scopeData = scopeData;
    }

    /**
     * 校验 Session 缓存的上下文是否仍与持久层一致。
     *
     * <p>持久化选择解析失败时，缓存无法证明自己与持久层一致，直接失效走重载。
     */
    public boolean isCachedContextValid(UserContext userContext) {
        if (userContext.getCurrentTenantId() == null) {
            return false;
        }
        AuthUserResponse user = scopeData.user();
        if (!isActiveUser(user)) {
            return false;
        }

        Map<String, Object> persistedSelection =
                PersistedSelectionParser.parseStrict(user);
        if (persistedSelection == null) {
            return false;
        }
        ScopeResolution resolved = resolve(userContext.getUserId(), persistedSelection);
        return resolved.matches(userContext);
    }

    /** 登录用户必须有效（存在、启用、未删除）；status 为 null 按无效处理。 */
    public boolean isActiveUser(AuthUserResponse user) {
        return isActive(user);
    }

    /**
     * 按以下顺序解析出生效作用域：持久化选择（ext_info）中的当前租户，缺失时回退到
     * 第一个有效租户作用域；归属租户缺失时默认为当前租户；当前租户内有有效授权即
     * 直接归属，否则只有在持久化选择为父级超管切换、用户在家租户拥有超管角色、
     * 且当前租户是家租户的后代时才走委派；委派时角色取当前租户的超管角色，否则
     * 取持久化选择的当前角色（必须同时通过授权关联与角色本身的有效性校验）。
     * 两条调用路径共用同一份解析结果，不再各自实现。
     *
     * <p>与旧实现的两处细微收敛：当前角色的有效性校验统一用严格的 {@code isActive}
     * 语义（重载路径旧实现对 status 为 null 的授权/角色放行，与缓存路径不一致，
     * 会导致缓存反复失效又反复重建）；角色校验统一以解析后的生效租户为准。
     * 委派时角色统一取当前租户的超管角色（缓存路径语义）：重载路径旧实现在委派
     * 下会保留持久化角色，但该角色能通过校验又同时让 assigned 为 false，
     * 只可能发生在授权或角色的 status 为 null 时，统一后两条路径不再分叉。
     */
    public ScopeResolution resolve(
            Long userId, Map<String, Object> persistedSelection) {
        Long tenantId = persistedLong(persistedSelection, "currentTenantId");
        if (tenantId == null) {
            tenantId = firstActiveAssignmentTenant(scopeData.assignments());
        }
        Long homeTenantId = persistedLong(persistedSelection, "homeTenantId");
        if (homeTenantId == null) {
            homeTenantId = tenantId;
        }

        AuthTenantResponse tenant = tenantId == null ? null : scopeData.tenant(tenantId);
        if (!isActive(tenant)) {
            return ScopeResolution.inactiveTenant(tenantId, homeTenantId);
        }

        boolean assigned = isAssigned(scopeData, tenantId);
        boolean delegated = false;
        AuthRoleResponse delegatedRole = null;
        if (!assigned
                && "PARENT_SUPER_ADMIN".equals(persistedString(persistedSelection, "switchMode"))
                && isParentSuperAdmin(scopeData, homeTenantId)) {
            List<Long> descendants = scopeData.descendantTenantIds(tenantId(homeTenantId));
            if (descendants != null && descendants.contains(tenantId)) {
                delegatedRole = scopeData.tenantSuperRole(tenantId(tenantId));
                delegated =
                        isActiveTenantSuperRole(delegatedRole, tenantId)
                                && isTenantSuperCode(delegatedRole.getCode());
            }
        }
        boolean belongs = assigned || delegated;

        String switchMode = delegated ? "PARENT_SUPER_ADMIN" : "NORMAL";
        Long switchFromTenantId =
                delegated ? persistedLong(persistedSelection, "switchFromTenantId") : null;

        Long roleId = null;
        String roleCode = null;
        if (delegated) {
            roleId = delegatedRole.getId();
            roleCode = delegatedRole.getCode();
        } else {
            Object persistedRole = persistedSelection.get("currentRole");
            if (persistedRole instanceof Map<?, ?> roleMap) {
                Object roleIdValue = roleMap.get("roleId");
                Object roleCodeValue = roleMap.get("roleKey");
                if (roleIdValue instanceof Number number && roleCodeValue instanceof String code) {
                    long candidateRoleId = number.longValue();
                    if (isCurrentRoleValid(scopeData, tenantId, candidateRoleId, code)) {
                        roleId = candidateRoleId;
                        roleCode = code;
                    }
                }
            }
        }
        return new ScopeResolution(
                tenantId, homeTenantId, switchMode, switchFromTenantId, roleId, roleCode, belongs, true);
    }

    /** 当前角色必须同时满足用户-租户-角色关联有效、角色本身有效。 即使 extInfo 中声明 super，也不能绕过用户的实际授权关系。 */
    private boolean isCurrentRoleValid(
            ScopeData scopeData, Long tenantId, long roleId, String roleCode) {
        if (tenantId == null) {
            return false;
        }
        List<AuthScopeRoleResponse> assignments = scopeData.assignments();
        boolean assigned =
                assignments != null
                        && assignments.stream()
                                .anyMatch(
                                        item ->
                                                item.getRoleId() != null
                                                        && roleId == item.getRoleId()
                                                        && tenantId.equals(item.getTenantId())
                                                        && isActive(item));
        if (!assigned) {
            return false;
        }
        AuthRoleResponse role = scopeData.role(roleId);
        return isActiveRoleInTenant(role, tenantId) && roleCode.equals(role.getCode());
    }

    private boolean isAssigned(ScopeData scopeData, Long tenantId) {
        List<AuthScopeRoleResponse> assignments = scopeData.assignments();
        return assignments != null
                && assignments.stream()
                        .anyMatch(
                                item ->
                                        tenantId.equals(item.getTenantId())
                                                && isActive(item)
                                                && item.getRoleId() != null
                                                && isActiveRoleInTenant(
                                                        scopeData.role(item.getRoleId()), tenantId));
    }

    private Long persistedLong(Map<String, Object> persistedSelection, String key) {
        Object value = persistedSelection.get(key);
        return value instanceof Number number ? number.longValue() : null;
    }

    private String persistedString(Map<String, Object> persistedSelection, String key) {
        Object value = persistedSelection.get(key);
        return value instanceof String text ? text : null;
    }

    private Long firstActiveAssignmentTenant(List<AuthScopeRoleResponse> assignments) {
        if (assignments == null) {
            return null;
        }
        return assignments.stream()
                .filter(this::isActive)
                .map(AuthScopeRoleResponse::getTenantId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private boolean isTenantSuperCode(String roleCode) {
        return "tenant_super".equals(roleCode) || "super".equals(roleCode);
    }

    private boolean isParentSuperAdmin(
            ScopeData scopeData, Long homeTenantId) {
        if (homeTenantId == null) {
            return false;
        }
        List<AuthScopeRoleResponse> assignments = scopeData.assignments();
        if (assignments == null) {
            return false;
        }
        return assignments.stream()
                .filter(item -> homeTenantId.equals(item.getTenantId()) && isActive(item))
                .map(AuthScopeRoleResponse::getRoleId)
                .map(scopeData::role)
                .anyMatch(
                        role ->
                                role != null
                                        && isTenantSuperCode(role.getCode())
                                        && isActiveRoleInTenant(role, homeTenantId));
    }

    private boolean isActiveRoleInTenant(AuthRoleResponse role, Long tenantId) {
        return isActive(role) && tenantId != null && tenantId.equals(role.getTenantId());
    }

    private boolean isActiveTenantSuperRole(AuthRoleResponse role, Long tenantId) {
        return isActiveRoleInTenant(role, tenantId) && isTenantSuperCode(role.getCode());
    }

    private TenantId tenantId(Long value) {
        return value == null ? null : new TenantId(value);
    }

    private boolean isActive(AuthUserResponse item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }

    private boolean isActive(AuthTenantResponse item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }

    private boolean isActive(AuthRoleResponse item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }

    private boolean isActive(AuthScopeRoleResponse item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }
}
