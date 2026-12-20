package com.shiyu.ai.common.web.auth;

import com.shiyu.ai.common.foundation.context.model.UserContext;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.RoleId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

/**
 * 把 Web 层 {@code UserContextHolder} 中的登录态转换为 kernel 层的 {@link ActorContext}，
 * 供业务代码以强类型标识（租户、用户、角色）读取当前操作者，而不直接依赖 Web 上下文。
 */
public final class ActorContextHttpAdapter {

    private ActorContextHttpAdapter() {}

    /**
     * 从当前线程的登录上下文组装操作者：租户与用户标识必填，角色标识可为空；
     * 归属租户（homeTenantId）缺失或非正数时回退为当前租户，超管标记取登录态的
     * {@code isSuperAdmin}。
     *
     * @return 当前操作者上下文
     * @throws ServiceException 当前租户或用户标识为空或非正数（未登录或上下文未注入）时抛出
     */
    public static ActorContext currentActor() {
        Long tenantId = UserContextHolder.getCurrentTenantId();
        Long userId = UserContextHolder.getUserId();
        if (tenantId == null || tenantId <= 0 || userId == null || userId <= 0) {
            throw new ServiceException("当前租户或用户上下文不存在");
        }
        Long currentRoleId = UserContextHolder.getCurrentRoleId();
        RoleId roleId = currentRoleId == null ? null : new RoleId(currentRoleId);
        return new ActorContext(
                new TenantId(tenantId),
                new UserId(userId),
                roleId,
                UserContextHolder.getCurrentRoleCode(),
                toTenantId(UserContextHolder.getHomeTenantId(), tenantId),
                UserContextHolder.getSwitchMode(),
                UserContextHolder.isSuperAdmin());
    }

    private static TenantId toTenantId(Long homeTenantId, long currentTenantId) {
        long resolved = homeTenantId == null || homeTenantId <= 0 ? currentTenantId : homeTenantId;
        return new TenantId(resolved);
    }

    /**
     * 同 {@link #currentActor()}，但上下文缺失时返回 {@code null} 而不抛异常，
     * 供允许匿名访问的入口使用。
     *
     * @return 当前操作者上下文；未登录或上下文未注入时为 {@code null}
     */
    public static ActorContext currentActorOrNull() {
        try {
            return currentActor();
        } catch (ServiceException ex) {
            return null;
        }
    }

    /**
     * 当前操作者所在的租户标识；上下文缺失时抛 {@link ServiceException}（同 {@link #currentActor()}）。
     *
     * @return 当前租户标识
     */
    public static long tenantId() {
        return currentActor().tenantId().value();
    }

    /**
     * 当前操作者的用户标识；上下文缺失时抛 {@link ServiceException}（同 {@link #currentActor()}）。
     *
     * @return 当前用户标识
     */
    public static long userId() {
        return currentActor().userId().value();
    }

    /**
     * 当前操作者是否为平台超管；上下文缺失时抛 {@link ServiceException}（同 {@link #currentActor()}）。
     *
     * @return 是平台超管时为 {@code true}
     */
    public static boolean platformAdmin() {
        return currentActor().platformAdmin();
    }

    /**
     * 直接读登录上下文中的归属租户标识，不做必填校验、也不回退当前租户。
     *
     * @return 归属租户标识；未设置时为 {@code null}
     */
    public static Long homeTenantId() {
        return UserContextHolder.getHomeTenantId();
    }

    /**
     * 直接读登录上下文中的租户切换模式标记（如超管切入其他租户时的模式），不做校验。
     *
     * @return 切换模式标记；未切换时为 {@code null}
     */
    public static String switchMode() {
        return UserContextHolder.getSwitchMode();
    }

    /**
     * 在指定登录上下文与租户作用域下同步执行任务：执行前替换当前线程的
     * {@code UserContextHolder} 与 {@code TenantScope}，{@code finally} 中恢复原值
     * （原值为空则清除），任务抛异常也不泄漏上下文。
     *
     * @param context 执行期间生效的登录上下文，不能为 {@code null}
     * @param tenantId 执行期间生效的租户作用域，不能为 {@code null}
     * @param action 要执行的任务，不能为 {@code null}
     * @throws IllegalArgumentException 任一参数为 {@code null} 时抛出
     */
    public static void runWithContext(
            com.shiyu.ai.common.foundation.context.model.UserContext context,
            TenantId tenantId,
            Runnable action) {
        if (context == null || tenantId == null || action == null) {
            throw new IllegalArgumentException("context, tenantId and action are required");
        }
        com.shiyu.ai.common.foundation.context.model.UserContext previousContext =
                UserContextHolder.getContext();
        TenantId previousTenant = TenantScope.current().orElse(null);
        try {
            UserContextHolder.setContext(context);
            TenantScope.set(tenantId);
            action.run();
        } finally {
            if (previousContext == null) UserContextHolder.clearContext();
            else UserContextHolder.setContext(previousContext);
            if (previousTenant == null) TenantScope.clear();
            else TenantScope.set(previousTenant);
        }
    }
}
