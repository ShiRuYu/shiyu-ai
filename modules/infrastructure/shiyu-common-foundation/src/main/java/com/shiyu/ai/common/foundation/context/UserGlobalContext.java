package com.shiyu.ai.common.foundation.context;

import com.shiyu.ai.common.foundation.context.model.UserContext;

/**
 * 用户上下文的线程级存储：普通 {@link ThreadLocal}，子线程不继承。
 *
 * <p>不用 {@code InheritableThreadLocal}：池化线程在某个请求线程上创建后会把
 * 该请求的用户（含 token）长期滞留，后续其他租户任务复用同一线程时审计操作人
 * 会记成首个用户。跨线程传递必须显式传播并在任务后还原/清除——节点池经
 * {@link UserContextPropagator}、托管线程池与调度池经 TaskContext、@Async 经
 * AsyncConfig 的装饰器。请求结束仍必须 {@link #clear()}，防请求线程复用串话。
 */
public class UserGlobalContext {
    private static final ThreadLocal<UserContext> USER_HOLDER = new ThreadLocal<>();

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
