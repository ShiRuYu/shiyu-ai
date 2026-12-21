package com.shiyu.ai.common.foundation.context;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.ThreadContextPropagator;

/**
 * 登录用户上下文的跨线程传播器：提交时捕获 {@link UserContext} 的防御性拷贝，
 * 工作线程安装拷贝、任务结束后还原原有上下文（原无上下文则清除，token 不
 * 滞留在池线程）。
 *
 * <p>经 {@code META-INF/services} 注册，供不依赖本模块的执行池（如 agent
 * 节点池）通过 {@code ThreadContextPropagation} 统一传播；托管线程池与
 * @Async 已有各自的 TaskContext/装饰器路径，不经此处。
 */
public class UserContextPropagator implements ThreadContextPropagator {

    /** ServiceLoader 要求的公开无参构造器。 */
    public UserContextPropagator() {}

    @Override
    public Snapshot capture() {
        UserContext current = UserContextHolder.getContext();
        UserContext snapshot = current == null ? null : current.copy();
        return () -> {
            UserContext previous = UserContextHolder.getContext();
            install(snapshot);
            return () -> install(previous);
        };
    }

    /** 安装一份上下文，空则清除——空快照不能保留工作线程上的残留用户。 */
    private static void install(UserContext context) {
        if (context == null) {
            UserContextHolder.clearContext();
        } else {
            // 每次安装再拷贝一份：周期/重试任务反复安装同一快照时，
            // 工作线程对上下文的修改不污染快照本身。
            UserContextHolder.setContext(context.copy());
        }
    }
}
