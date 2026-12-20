package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.agent.implementation.service.AuditService;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.common.web.auth.ClientIpResolver;
import com.shiyu.ai.common.web.interceptor.WebInvokeInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.servlet.HandlerInterceptor;

import java.util.HashMap;
import java.util.Map;
import java.util.Locale;

/**
 * /api/** 请求审计：preHandle 只记开始时间，afterCompletion 按路径推导动作与目标并写入审计
 * （租户、用户、客户端 IP、状态、耗时、成败）；成败按异常、HTTP 状态与响应体失败
 * 标记判定，控制器直返失败 Result（HTTP 200）同样记 FAILED。无登录上下文或命中
 * 跳过路径（favicon、api-docs、actuator、uploads 等）不写，审计自身异常只记
 * warn 带堆栈，不影响响应。
 */
@Slf4j
public class AuditInterceptor implements HandlerInterceptor {

    /**
     * 审计记录写入服务。
     */
    private final AuditService auditService;
    /**
     * 审计记录来源 IP 的解析器。
     */
    private final ClientIpResolver clientIpResolver;

    /** 记录请求开始时间 */
    private static final ThreadLocal<Long> START_TIME = new ThreadLocal<>();

    /**
     * 注入审计写入与客户端 IP 解析依赖。
     *
     * @param auditService 审计记录写入服务。
     * @param clientIpResolver 客户端 IP 解析器。
     */
    public AuditInterceptor(AuditService auditService, ClientIpResolver clientIpResolver) {
        this.auditService = auditService;
        this.clientIpResolver = clientIpResolver;
    }

    /**
     * 记录请求开始时间到 ThreadLocal 供 afterCompletion 计算耗时，始终放行。
     *
     * @param request 当前 HTTP 请求，本方法不读取其内容。
     * @param response 当前 HTTP 响应，本方法不写入。
     * @param handler 目标处理器，本方法不使用。
     * @return 恒为 true，审计不拦截请求。
     */
    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        START_TIME.set(System.currentTimeMillis());
        return true;
    }

    /**
     * 计算耗时并写入一条审计：跳过路径或无登录上下文时不写；存在异常、状态码不小于
     * 400 或响应体为失败 Result 记 FAILED，否则记 SUCCESS；无论成败都清理
     * ThreadLocal。
     *
     * @param request 当前 HTTP 请求，提供方法与 URI 以推导动作和目标。
     * @param response 当前 HTTP 响应，提供状态码判定成败。
     * @param handler 目标处理器，本方法不使用。
     * @param ex 处理器抛出的异常，无异常时为 null，其消息作为错误信息入审计。
     */
    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex) {
        try {
            Long startTime = START_TIME.get();
            if (startTime == null) return;

            long durationMs = System.currentTimeMillis() - startTime;
            String method = request.getMethod();
            String path = request.getRequestURI();

            // 跳过不需要审计的路径
            if (shouldSkip(path)) return;

            var actor = ActorContextHttpAdapter.currentActorOrNull();
            if (actor == null) return;

            String action = resolveAction(method, path);
            String targetType = resolveTargetType(path);
            String targetId = resolveTargetId(path);
            Object failureCode = request.getAttribute(WebInvokeInterceptor.RESULT_FAILURE_CODE);
            boolean failed = ex != null || response.getStatus() >= 400 || failureCode != null;
            String result = failed ? "FAILED" : "SUCCESS";
            String errorMsg =
                    ex != null
                            ? ex.getMessage()
                            : (String)
                                    request.getAttribute(
                                            WebInvokeInterceptor.RESULT_FAILURE_MESSAGE);

            Map<String, Object> detail = new HashMap<>();
            detail.put("method", method);
            detail.put("path", path);
            detail.put("status", response.getStatus());
            if (failureCode != null) {
                detail.put("resultCode", failureCode);
            }

            auditService.record(
                    actor.tenantId(),
                    actor.userId().value(),
                    clientIpResolver.currentClientIp(),
                    action,
                    targetType,
                    targetId,
                    detail,
                    result,
                    errorMsg,
                    durationMs);

        } catch (Exception e) {
            log.warn(
                    "审计拦截器异常: method={}, uri={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    e);
        } finally {
            START_TIME.remove();
        }
    }

    private boolean shouldSkip(String path) {
        return path.startsWith("/favicon")
                || path.startsWith("/webjars")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/swagger-ui/")
                || path.startsWith("/actuator")
                || path.startsWith("/uploads");
    }

    private String resolveAction(String method, String path) {
        if (path.startsWith("/api/iam/auth")) return "AUTH_" + method;
        if (path.startsWith("/api/agent")) return "AGENT_" + method;
        if (path.startsWith("/api/knowledge")) return "KNOWLEDGE_" + method;
        if (path.startsWith("/api/iam")) return "SYSTEM_" + method;
        if (path.startsWith("/api/governance/usage")) return "USAGE_" + method;
        if (path.startsWith("/api/")) {
            String domain = resolveTargetType(path);
            if (!"unknown".equals(domain)) {
                return domain.toUpperCase(Locale.ROOT) + "_" + method;
            }
        }
        return "API_" + method;
    }

    private String resolveTargetType(String path) {
        String[] segments = path.split("/");
        if (segments.length >= 3 && "api".equals(segments[1])) {
            return segments[2];
        }
        return "unknown";
    }

    private String resolveTargetId(String path) {
        String[] segments = path.split("/");
        for (int i = 0; i < segments.length - 1; i++) {
            try {
                Long.parseLong(segments[i]);
                return segments[i];
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }
}
