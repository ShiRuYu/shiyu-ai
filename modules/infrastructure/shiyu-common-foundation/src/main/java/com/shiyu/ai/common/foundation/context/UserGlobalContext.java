package com.shiyu.ai.common.foundation.context;

import com.shiyu.ai.common.foundation.context.model.UserContext;

/**
 * 用户上下文的线程级存储：{@link InheritableThreadLocal}，子线程可继承父线程上下文。
 *
 * <p>请求结束必须 {@link #clear()}，否则线程池复用会把上一请求的用户带到下一请求。
 */
public class UserGlobalContext {
    private static final ThreadLocal<UserContext> USER_HOLDER = new InheritableThreadLocal<>();

    /**
     * 把用户上下文绑定到当前线程，覆盖已有值。
     *
     * @param user 当前登录用户上下文
     */
    public static void set(UserContext user) {
        USER_HOLDER.set(user);
    }

    /**
     * 取当前线程绑定的用户上下文。
     *
     * @return 当前用户上下文，未设置时为 null
     */
    public static UserContext get() {
        return USER_HOLDER.get();
    }

    /** 移除当前线程的用户上下文。 */
    public static void clear() {
        USER_HOLDER.remove();
    }
}
