package com.shiyu.ai.kernel.context;

import com.shiyu.ai.kernel.error.DomainAccessDeniedException;

import java.io.Serializable;
import java.util.Objects;

/**
 * 操作者上下文：一次调用的身份与租户作用域，全链路透传，
 * 数据隔离与权限校验都以它为准。tenantId 与 userId 必填，
 * 其余字段按登录态可空（未选角色、未切换租户时为 null）。
 *
 * @param tenantId 当前租户，数据隔离边界
 * @param userId 当前用户
 * @param activeRoleId 当前激活角色，未选时可空
 * @param activeRoleCode 当前激活角色编码，未选时可空
 * @param homeTenantId 用户归属的主租户，切换后仍指向原租户
 * @param switchMode 租户切换模式，如 PARENT_SUPER_ADMIN，未切换时可空
 * @param platformAdmin 是否平台管理员（跨租户放行口径）
 */
public record ActorContext(
        TenantId tenantId,
        UserId userId,
        RoleId activeRoleId,
        String activeRoleCode,
        TenantId homeTenantId,
        String switchMode,
        boolean platformAdmin)
        implements Serializable {

    public ActorContext(TenantId tenantId, UserId userId, boolean platformAdmin) {
        this(tenantId, userId, null, null, tenantId, null, platformAdmin);
    }

    public ActorContext(
            TenantId tenantId, UserId userId, RoleId activeRoleId, boolean platformAdmin) {
        this(tenantId, userId, activeRoleId, null, tenantId, null, platformAdmin);
    }

    public ActorContext {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(userId, "userId must not be null");
    }

    /**
     * 是否处于父级超级管理员委派切换状态（以主租户超管身份进入后代租户）。
     *
     * @return switchMode 为 PARENT_SUPER_ADMIN 时为 true
     */
    public boolean parentSuperAdminSwitch() {
        return "PARENT_SUPER_ADMIN".equals(switchMode);
    }

    public void requireTenant(TenantId resourceTenantId) {
        Objects.requireNonNull(resourceTenantId, "resourceTenantId must not be null");
        if (!tenantId.equals(resourceTenantId)) {
            throw new DomainAccessDeniedException(
                    "TENANT_MISMATCH",
                    "The requested resource does not belong to the actor tenant");
        }
    }
}
