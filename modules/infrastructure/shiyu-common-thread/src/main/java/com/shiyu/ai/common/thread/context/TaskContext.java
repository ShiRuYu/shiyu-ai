package com.shiyu.ai.common.thread.context;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.slf4j.MDC;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * 任务上下文：提交线程在任务提交时捕获的强类型身份快照。
 *
 * <p>只携带真实存在的请求身份：租户取自 {@link TenantScope}，用户取自 {@link UserContextHolder}，
 * 并携带 MDC 快照（含 traceId），使异步任务日志能与触发请求串联。
 * 不再使用无类型 Map——调用方无法从 Map 里读出类型安全的租户/用户，旧实现里也从没有任何生产代码
 * 往 Map 里写过租户或用户信息。{@code ActorContext} 是按需从 {@code UserContext} 派生的值对象，
 * 本模块不另设持有者，直接复用上述两个已有持有者。
 *
 * <p>快照不可变：捕获时对 {@link UserContext} 做深拷贝（extInfo 也拷贝），提交线程事后修改
 * 不影响已捕获的快照；读取时同样返回拷贝。安装空快照会清除工作线程上残留的租户/用户身份，
 * 防止上一个任务的身份泄漏到下一个任务。
 */
public final class TaskContext {

    private final TenantId tenantId;
    private final UserContext userContext;
    private final Map<String, String> mdcContext;

    /**
     * 创建任务上下文快照。
     *
     * @param tenantId 租户标识，可为空（表示提交线程未绑定租户）
     * @param userContext 用户上下文，可为空（表示提交线程未登录）
     */
    public TaskContext(TenantId tenantId, UserContext userContext) {
        this(tenantId, userContext, null);
    }

    /**
     * 创建任务上下文快照（含 MDC）。
     *
     * @param tenantId 租户标识，可为空（表示提交线程未绑定租户）
     * @param userContext 用户上下文，可为空（表示提交线程未登录）
     * @param mdcContext MDC 快照，可为空（安装时清空工作线程 MDC 防串扰）
     */
    public TaskContext(TenantId tenantId, UserContext userContext, Map<String, String> mdcContext) {
        this.tenantId = tenantId;
        this.userContext = copy(userContext);
        this.mdcContext = mdcContext == null ? null : new HashMap<>(mdcContext);
    }

    /**
     * 捕获当前线程的身份快照：租户来自 {@link TenantScope}，用户来自 {@link UserContextHolder}。
     *
     * @return 当前线程的身份快照，两部分都可能为空
     */
    public static TaskContext capture() {
        return new TaskContext(
                TenantScope.current().orElse(null),
                UserContextHolder.getContext(),
                MDC.getCopyOfContextMap());
    }

    /**
     * 读取当前线程的身份快照（按需从租户/用户持有者实时读取，始终与真实持有者一致）。
     *
     * @return 当前线程的身份快照
     */
    public static TaskContext current() {
        return capture();
    }

    /** 清除当前线程的租户、用户身份与 MDC。 */
    public static void clear() {
        TenantScope.clear();
        UserContextHolder.clearContext();
        MDC.clear();
    }

    /**
     * 把本快照安装到当前线程。快照中为空的部分会清除当前线程上对应的旧身份，
     * 而不是保留它——这是防止池化线程上身份串户的关键。
     */
    public void install() {
        if (tenantId == null) {
            TenantScope.clear();
        } else {
            TenantScope.set(tenantId);
        }
        if (userContext == null) {
            UserContextHolder.clearContext();
        } else {
            UserContextHolder.setContext(copy(userContext));
        }
        if (mdcContext == null || mdcContext.isEmpty()) {
            MDC.clear();
        } else {
            MDC.setContextMap(new HashMap<>(mdcContext));
        }
    }

    /**
     * 在安装本快照的前提下执行有返回值的动作，执行完后还原调用线程原有的快照。
     * 还原时先对原有快照做捕获（而不是直接持有可变引用），避免原地修改导致还原失效。
     *
     * @param snapshot 要安装的快照
     * @param action 要执行的动作
     * @param <T> 返回值类型
     * @return 动作的返回值
     * @throws Exception 动作抛出的异常原样抛出
     */
    public static <T> T runWith(TaskContext snapshot, Callable<T> action) throws Exception {
        TaskContext previous = capture();
        try {
            snapshot.install();
            return action.call();
        } finally {
            previous.install();
        }
    }

    /**
     * 在安装本快照的前提下执行动作，执行完后还原调用线程原有的快照。
     *
     * @param snapshot 要安装的快照
     * @param action 要执行的动作
     */
    public static void runWith(TaskContext snapshot, Runnable action) {
        TaskContext previous = capture();
        try {
            snapshot.install();
            action.run();
        } finally {
            previous.install();
        }
    }

    /**
     * 在安装本快照的前提下执行有返回值的动作，执行完后还原调用线程原有的快照。
     *
     * @param snapshot 要安装的快照
     * @param action 要执行的动作
     * @param <T> 返回值类型
     * @return 动作的返回值
     */
    public static <T> T runWith(TaskContext snapshot, Supplier<T> action) {
        TaskContext previous = capture();
        try {
            snapshot.install();
            return action.get();
        } finally {
            previous.install();
        }
    }

    /**
     * 快照中的租户标识，可为空。
     *
     * @return 租户标识
     */
    public TenantId tenantId() {
        return tenantId;
    }

    /**
     * 快照中的用户上下文（防御性拷贝），可为空。
     *
     * @return 用户上下文的拷贝
     */
    public UserContext userContext() {
        return copy(userContext);
    }

    /**
     * 快照中的 MDC（含 traceId，防御性拷贝），可为空。
     *
     * @return MDC 快照拷贝
     */
    public Map<String, String> mdcContext() {
        return mdcContext == null ? null : new HashMap<>(mdcContext);
    }

    private static UserContext copy(UserContext source) {
        if (source == null) {
            return null;
        }
        UserContext copy = new UserContext();
        copy.setUserId(source.getUserId());
        copy.setToken(source.getToken());
        copy.setUserType(source.getUserType());
        copy.setLoginTime(source.getLoginTime());
        copy.setExpireTime(source.getExpireTime());
        copy.setIpaddr(source.getIpaddr());
        copy.setLoginLocation(source.getLoginLocation());
        copy.setBrowser(source.getBrowser());
        copy.setOs(source.getOs());
        copy.setUsername(source.getUsername());
        copy.setNickName(source.getNickName());
        copy.setAvatar(source.getAvatar());
        copy.setExtInfo(source.getExtInfo() == null ? null : new HashMap<>(source.getExtInfo()));
        copy.setHomeTenantId(source.getHomeTenantId());
        copy.setCurrentTenantId(source.getCurrentTenantId());
        copy.setCurrentRoleId(source.getCurrentRoleId());
        copy.setCurrentRoleCode(source.getCurrentRoleCode());
        copy.setSwitchMode(source.getSwitchMode());
        copy.setSwitchFromTenantId(source.getSwitchFromTenantId());
        return copy;
    }
}
