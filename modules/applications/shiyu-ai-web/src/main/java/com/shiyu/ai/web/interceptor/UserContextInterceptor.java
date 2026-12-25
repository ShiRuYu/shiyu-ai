package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.web.auth.ClientIpResolver;
import com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.iam.implementation.application.service.AuthContextService;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.error.ControlFlowSignalException;

import cn.dev33.satoken.exception.NotLoginException;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;

import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import java.io.IOException;

/**
 * 请求用户上下文编排拦截器：校验登录、复用或重载 Session 中的用户/租户/角色作用域并绑定
 * 线程上下文。未登录/token 无效/会话作用域已失效写 401，系统故障（DB、配置等）写 500，
 * 两者严格区分，避免故障伪装成未登录。
 *
 * <p>本类只做请求编排：登录检查、缓存 / 重载两条路径的分发、异常翻译为 401/500、
 * 线程上下文的绑定与清理。具体职责已拆出：
 * <ul>
 *   <li>{@link ScopeResolver}：租户 / 角色 / 委派校验的唯一可信实现；
 *   <li>{@link ScopeData}：单次请求内只加载一次的作用域数据；
 *   <li>{@link ScopeResolution}：解析出的生效作用域；
 *   <li>{@link PersistedSelectionParser}：ext_info 持久化选择的解析；
 *   <li>{@link UserContextAssembler}：用户上下文展示字段的组装；
 *   <li>{@link UserAgentParser}：User-Agent 解析。
 * </ul>
 */
@Slf4j
@Component
public class UserContextInterceptor implements AsyncHandlerInterceptor {

    /**
     * 作用域数据加载服务（用户、租户与角色）。
     */
    private final AuthContextService authContextService;
    /**
     * 客户端 IP 解析器，供上下文组装记录来源 IP。
     */
    private final ClientIpResolver clientIpResolver;
    /** 登录检查与 session 上下文缓存读写的会话入口。 */
    private final SaTokenHelper saTokenHelper;
    private final UserContextAssembler assembler;

    /**
     * 组装请求上下文拦截器的协作依赖。
     *
     * @param authContextService 作用域数据（用户 / 租户 / 角色）加载服务。
     * @param clientIpResolver 客户端 IP 解析器。
     * @param saTokenHelper 登录检查与 session 上下文缓存读写的会话入口。
     */
    public UserContextInterceptor(
            AuthContextService authContextService,
            ClientIpResolver clientIpResolver,
            SaTokenHelper saTokenHelper) {
        this.authContextService = authContextService;
        this.clientIpResolver = clientIpResolver;
        this.saTokenHelper = saTokenHelper;
        this.assembler = new UserContextAssembler(clientIpResolver, saTokenHelper);
    }

    /**
     * 非 REQUEST 派发直接放行；先清线程上下文残留，OPTIONS 放行；未登录写 401 拦截。Session
     * 缓存上下文经作用域校验有效则刷新复用，失效则清除后从持久层重载并回写 Session；成功后
     * 绑定 UserContext、TenantScope 与请求 actor 属性。认证类失败（未登录、token 无效、
     * 用户/租户已停用或不再属于租户）清上下文写 401；其余系统故障清上下文写 500。
     *
     * @param request 当前 HTTP 请求，提供派发类型、方法与 URI。
     * @param response 拦截时写入 401/500 统一结果体。
     * @param handler 目标处理器，本方法不使用。
     * @return 放行返回 true；未登录或上下文加载失败返回 false。
     */
    @Override
    public boolean preHandle(
            HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull Object handler)
            throws Exception {
        if (request.getDispatcherType() != DispatcherType.REQUEST) return true;
        // Servlet 工作线程可被异步请求复用；先移除上一次请求遗留的线程上下文。
        UserContextHolder.clearContext();
        TenantScope.clear();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;

        Long userId = null;
        try {
            if (!saTokenHelper.isFrameworkLogin()) {
                log.warn("用户未登录，拦截请求: uri={}", request.getRequestURI());
                writeUnauthorized(response, "未登录或登录已失效");
                return false;
            }

            userId = saTokenHelper.getCurrentUserId();
            UserContext userContext = saTokenHelper.getUserContextFromSession();
            // 单次请求内只加载一次作用域数据：租户作用域查一次，每个角色最多查一次，
            // 缓存校验与重载共用同一份加载结果。
            ScopeData scopeData = new ScopeData(authContextService, userId);
            ScopeResolver resolver = new ScopeResolver(scopeData);

            if (userContext != null && userId.equals(userContext.getUserId())) {
                // Session 上下文仍需校验用户、租户和角色的运行期状态。
                if (resolver.isCachedContextValid(userContext)) {
                    assembler.refreshCached(userContext, request);
                    UserContextHolder.setContext(userContext);
                    bindTenantScope(userContext);
                    bindRequestActor(request, userContext);
                    return true;
                } else {
                    // 切换租户或角色后 ext_info 已持久化，旧 Session 不能继续作为授权依据。
                    // 清除无效缓存，随后由 loadScopeContext 从持久层重新加载。
                    log.debug("检测到用户 Session 上下文失效，重新加载: userIdPresent={}", userId != null);
                    saTokenHelper.clearUserContextSession();
                }
            }

            // 缓存不存在或已失效时，重新加载用户上下文。
            userContext = assembler.newContext(userId, request);
            loadScopeContext(userId, userContext, scopeData, resolver);

            UserContextHolder.setContext(userContext);
            bindTenantScope(userContext);
            bindRequestActor(request, userContext);
            try {
                saTokenHelper.saveUserContextToSession(userContext);
            } catch (Exception ignored) {
            }

            log.debug(
                    "用户上下文加载完成: userIdPresent={}, homeTenantSelected={}, currentTenantSelected={},"
                            + " roleSelected={}, switchModePresent={}",
                    userId != null,
                    userContext.getHomeTenantId() != null,
                    userContext.getCurrentTenantId() != null,
                    userContext.getCurrentRoleId() != null,
                    userContext.getSwitchMode() != null);

            return true;
        } catch (Exception e) {
            UserContextHolder.clearContext();
            TenantScope.clear();
            if (isAuthenticationFailure(e)) {
                log.warn(
                        "用户上下文已失效，拦截请求: uri={}, userId={}, error={}",
                        request.getRequestURI(),
                        userId,
                        e.toString());
                writeError(
                        response,
                        HttpServletResponse.SC_UNAUTHORIZED,
                        BizResultCode.UNAUTHORIZED,
                        "登录已失效，请重新登录");
            } else {
                // DB/配置等系统故障不能伪装成未登录：写 500 并保留完整堆栈。
                log.error(
                        "加载用户上下文系统故障，拦截请求: uri={}, userId={}",
                        request.getRequestURI(),
                        userId,
                        e);
                writeError(
                        response,
                        HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                        BizResultCode.ERROR,
                        "系统内部错误");
            }
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private void loadScopeContext(
            Long userId, UserContext userContext, ScopeData scopeData, ScopeResolver resolver) {
        try {
            AuthUserResponse user = scopeData.user();
            if (!resolver.isActiveUser(user)) {
                throw new AuthenticationContextException("登录用户不存在或已停用");
            }

            userContext.setUsername(user.getUsername());
            userContext.setNickName(user.getNickName());
            userContext.setAvatar(user.getAvatar());

            // extInfo 解析失败时按空选择处理，回退到第一个有效租户作用域。
            ScopeResolution resolved =
                    resolver.resolve(
                            userId, PersistedSelectionParser.parseLenient(user));
            if (!resolved.tenantActive()) {
                throw new AuthenticationContextException("当前租户不存在或已停用");
            }
            if (!resolved.belongs()) {
                throw new AuthenticationContextException("用户不再属于当前租户");
            }
            resolved.applyTo(userContext);
        } catch (AuthenticationContextException e) {
            throw e;
        } catch (Exception e) {
            // 只记一行摘要，完整堆栈由 preHandle 外层 catch 统一打印，避免重复。
            // 系统故障原样包装上抛，由外层写 500，不与认证失效混同。
            log.warn("加载租户上下文失败: userId={}, error={}", userId, e.toString());
            throw new IllegalStateException("加载用户租户作用域失败", e);
        }
    }

    private void writeUnauthorized(HttpServletResponse response, String message)
            throws IOException {
        writeError(
                response, HttpServletResponse.SC_UNAUTHORIZED, BizResultCode.UNAUTHORIZED, message);
    }

    private void writeError(
            HttpServletResponse response, int status, BizResultCode code, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=utf-8");
        response.getWriter().print(JSONUtils.toJsonString(Result.fail(code, message)));
    }

    /**
     * 判定失败是否属于认证失效（401）：本类作用域失效标记，或 cause 链上的 Sa-Token
     * 未登录异常（token 无效/过期/被顶下线）。其余一律系统故障（500）。
     */
    private static boolean isAuthenticationFailure(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof AuthenticationContextException
                    || current instanceof NotLoginException) {
                return true;
            }
        }
        return false;
    }

    /**
     * 会话作用域已失效（用户/租户停用或不再属于租户），与系统故障区分，映射 401。
     * 内部信号：只在本拦截器内被识别并写 401，不逃逸到全局异常处理器。
     */
    private static final class AuthenticationContextException
            extends ControlFlowSignalException {
        AuthenticationContextException(String message) {
            super("AUTHENTICATION_CONTEXT_INVALID", message);
        }
    }


    /**
     * 请求结束后清理 UserContext 与 TenantScope 线程上下文，防止工作线程复用串话。
     *
     * @param request 当前 HTTP 请求，本方法不使用。
     * @param response 当前 HTTP 响应，本方法不使用。
     * @param handler 目标处理器，本方法不使用。
     * @param ex 处理器抛出的异常，本方法不使用，清理无条件执行。
     */
    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex) {
        UserContextHolder.clearContext();
        TenantScope.clear();
    }

    @Override
    public void afterConcurrentHandlingStarted(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserContextHolder.clearContext();
        TenantScope.clear();
    }

    private void bindTenantScope(UserContext userContext) {
        Long tenantId = userContext.getCurrentTenantId();
        if (tenantId == null || tenantId <= 0) {
            throw new IllegalStateException("tenant context must be positive");
        }
        TenantScope.set(new TenantId(tenantId));
    }

    private void bindRequestActor(HttpServletRequest request, UserContext userContext) {
        request.setAttribute(WebInvokeInterceptor.ACTOR_USER_ID, userContext.getUserId());
        request.setAttribute(
                WebInvokeInterceptor.ACTOR_TENANT_ID, userContext.getCurrentTenantId());
    }
}
