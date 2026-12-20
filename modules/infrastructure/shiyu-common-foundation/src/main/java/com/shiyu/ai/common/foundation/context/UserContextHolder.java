package com.shiyu.ai.common.foundation.context;

import com.shiyu.ai.common.foundation.context.model.UserContext;

import com.shiyu.ai.common.foundation.enums.UserTypeEnum;

/**
 * 当前登录用户上下文的静态访问门面，底层存储见 {@link UserGlobalContext}。
 *
 * <p>各字段 getter 在无上下文（未登录/未设置）时返回 null，布尔判断返回 false。
 */
public final class UserContextHolder {

    private UserContextHolder() {}

    /**
     * 把用户上下文绑定到当前线程（请求开始/登录校验后调用）。
     *
     * @param userContext 当前登录用户上下文
     */
    public static void setContext(UserContext userContext) {
        UserGlobalContext.set(userContext);
    }

    /**
     * 取当前线程绑定的用户上下文。
     *
     * @return 当前用户上下文，未设置时为 null
     */
    public static UserContext getContext() {
        return UserGlobalContext.get();
    }

    /** 清除当前线程的用户上下文，请求结束时必须调用以防线程复用串话。 */
    public static void clearContext() {
        UserGlobalContext.clear();
    }

    /**
     * 取当前用户上下文，同 {@link #getContext()}。
     *
     * @return 当前用户上下文，未设置时为 null
     */
    public static UserContext getUserContext() {
        return getContext();
    }

    /** 当前用户 ID；无上下文时为 null。 */
    public static Long getUserId() {
        UserContext user = getUserContext();
        return user != null ? user.getUserId() : null;
    }

    /** 当前用户名；无上下文时为 null。 */
    public static String getUsername() {
        UserContext user = getUserContext();
        return user != null ? user.getUsername() : null;
    }

    /** 当前用户类型；无上下文时为 null。 */
    public static UserTypeEnum getUserType() {
        UserContext user = getUserContext();
        return user != null ? user.getUserType() : null;
    }

    /** 当前线程是否已绑定用户上下文（即已登录）。 */
    public static boolean isLogin() {
        return getUserContext() != null;
    }

    /** 用户默认/登录租户。 */
    public static Long getHomeTenantId() {
        UserContext user = getUserContext();
        return user != null ? user.getHomeTenantId() : null;
    }

    /** 当前操作租户 ID。 */
    public static Long getCurrentTenantId() {
        UserContext user = getUserContext();
        return user != null ? user.getCurrentTenantId() : null;
    }

    /** 当前角色编码 */
    public static String getCurrentRoleCode() {
        UserContext user = getUserContext();
        return user != null ? user.getCurrentRoleCode() : null;
    }

    /** 当前操作租户下生效的角色 ID；无上下文时为 null。 */
    public static Long getCurrentRoleId() {
        UserContext user = getUserContext();
        return user != null ? user.getCurrentRoleId() : null;
    }

    /** 租户切换模式（NORMAL 或 PARENT_SUPER_ADMIN）；无上下文时为 null。 */
    public static String getSwitchMode() {
        UserContext user = getUserContext();
        return user != null ? user.getSwitchMode() : null;
    }

    /** 是否处于父租户超级管理员切换到子租户的操作模式。 */
    public static boolean isParentSuperAdminSwitch() {
        UserContext user = getUserContext();
        return user != null && user.isParentSuperAdminSwitch();
    }

    /** 当前角色是否为超级管理员（tenant_super 或 super）。 */
    public static boolean isSuperAdmin() {
        UserContext user = getUserContext();
        return user != null && user.isSuperAdmin();
    }
}
