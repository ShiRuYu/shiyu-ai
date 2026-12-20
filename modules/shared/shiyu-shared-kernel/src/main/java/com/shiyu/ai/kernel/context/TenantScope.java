package com.shiyu.ai.kernel.context;

import java.util.Optional;
import java.util.function.Supplier;

/**
 * 当前线程的租户作用域（ThreadLocal）：入口层绑定、持久化层读取，租户过滤与
 * 一致性校验都以它为准。用后须 {@link #clear()} 防线程池复用串租户；
 * 临时切换用 {@link #withTenant} 自动恢复原绑定。
 */
public final class TenantScope {

    private static final ThreadLocal<TenantId> CURRENT = new ThreadLocal<>();

    private TenantScope() {}

    /**
     * 把租户绑定到当前线程，覆盖已有绑定。
     *
     * @param tenantId 要绑定的租户，必填，为 null 抛 IllegalArgumentException
     */
    public static void set(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        CURRENT.set(tenantId);
    }

    /**
     * 读取当前绑定的租户，不抛错。
     *
     * @return 已绑定的租户，未绑定时为空 Optional
     */
    public static Optional<TenantId> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    /**
     * 读取当前租户，作为租户数据访问的前置断言。
     *
     * @return 当前绑定的租户；未绑定抛 IllegalStateException
     */
    public static TenantId require() {
        TenantId tenantId = CURRENT.get();
        if (tenantId == null) {
            throw new IllegalStateException(
                    "tenant scope is required for tenant-owned persistence");
        }
        return tenantId;
    }

    /**
     * 校验命令声明的租户与当前执行作用域一致。
     *
     * @param tenantId 命令声明的目标租户。
     * @return 当前作用域中的租户。
     */
    public static TenantId requireMatches(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        TenantId current = require();
        if (!current.equals(tenantId)) {
            throw new IllegalArgumentException(
                    "tenantId does not match the current tenant scope");
        }
        return current;
    }

    /**
     * 当调用线程已经绑定租户时校验命令租户；未绑定时不创建新的作用域，
     * 由具体持久化入口按用途决定是否拒绝。
     *
     * @param tenantId 命令声明的目标租户。
     */
    public static void requireMatchesIfBound(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        current().ifPresent(current -> {
            if (!current.equals(tenantId)) {
                throw new IllegalArgumentException(
                        "tenantId does not match the current tenant scope");
            }
        });
    }

    /**
     * 清除当前线程的租户绑定，请求结束时调用，防止线程复用串租户。
     */
    public static void clear() {
        CURRENT.remove();
    }

    /**
     * 在指定租户作用域内执行 action，结束后恢复原绑定（原无绑定则清除），
     * action 抛异常也恢复。
     *
     * @param tenantId 临时作用域的租户，必填
     * @param action 在该作用域内执行的动作，必填
     * @param <T> action 返回值类型
     * @return action 的返回值
     */
    public static <T> T withTenant(TenantId tenantId, Supplier<T> action) {
        if (action == null) {
            throw new IllegalArgumentException("action is required");
        }
        TenantId previous = CURRENT.get();
        set(tenantId);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                clear();
            } else {
                set(previous);
            }
        }
    }
}
