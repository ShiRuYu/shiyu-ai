package com.shiyu.ai.common.web.interceptor;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.map.MapUtil;

import com.shiyu.ai.common.foundation.context.UserGlobalContext;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.LoggerUtil;
import com.shiyu.ai.common.web.filter.RepeatedlyRequestWrapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import java.io.BufferedReader;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Web 请求日志拦截器：入口生成/透传 {@code traceId} 并写入 MDC、记录请求开始与
 * 脱敏后的参数，出口按状态码分级记录耗时与结果，最后清理 MDC 与用户全局上下文。
 * 不做鉴权、不拦截请求。
 */
public class WebInvokeInterceptor implements HandlerInterceptor {

    /** 请求属性名：上游鉴权环节写入的当前用户标识，供本拦截器打日志时读取。 */
    public static final String ACTOR_USER_ID = "shiyu.actor.userId";
    /** 请求属性名：上游鉴权环节写入的当前租户标识，供本拦截器打日志时读取。 */
    public static final String ACTOR_TENANT_ID = "shiyu.actor.tenantId";

    /** 链路追踪标识的请求头名，同时也是 MDC 中的键名。 */
    private static final String TRACE_ID = "traceId";
    private static final String START_NANOS = WebInvokeInterceptor.class.getName() + ".startNanos";
    /** 单条参数日志的最大长度，超出部分截断并标注 {@code ...(truncated)}。 */
    private static final int MAX_LOG_VALUE_LENGTH = 2048;
    private static final String[] SENSITIVE_FIELDS = {
        "token",
        "authorization",
        "password",
        "secret",
        "accessKey",
        "secretKey",
        "apiKey",
        "api-key",
        "api_key",
        "access_token",
        "refresh_token",
        "cookie",
        "prompt",
        "content"
    };
    private static final Pattern SENSITIVE_VALUE_PATTERN =
            Pattern.compile(
                    "(?i)([\\\"']?(?:"
                            + String.join("|", SENSITIVE_FIELDS)
                            + ")[\\\"']?\\s*[:=]\\s*)"
                            + "(\\\"(?:\\\\.|[^\\\"\\\\])*\\\"|'(?:\\\\.|[^'\\\\])*'|[^,}&\\s]+)");

    /**
     * 请求入口：优先透传请求头中的 {@code traceId}，缺失时生成无连字符 UUID，
     * 写入 MDC 并记录起始时间；随后记录请求方法、URI、用户/租户标识，以及脱敏后的
     * 参数（JSON 请求只读 {@link RepeatedlyRequestWrapper} 的可重复读请求体，
     * 其他请求读参数 Map；敏感字段值掩码、超长截断）。
     *
     * @param request 当前请求
     * @param response 当前响应，未使用
     * @param handler 目标处理器，未使用
     * @return 恒为 {@code true}，不拦截请求
     */
    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String traceId = request.getHeader(TRACE_ID);
        if (traceId == null || traceId.isBlank()) {
            traceId = UUID.randomUUID().toString().replace("-", "");
        }
        MDC.put(TRACE_ID, traceId);
        request.setAttribute(START_NANOS, System.nanoTime());

        LoggerUtil.WEB_LOGGER.info(
                "request started method={}, uri={}, traceId={}, userId={}, tenantId={}",
                request.getMethod(),
                request.getRequestURI(),
                traceId,
                request.getAttribute(ACTOR_USER_ID),
                request.getAttribute(ACTOR_TENANT_ID));

        // 打印请求参数
        if (isJsonRequest(request)) {
            String jsonParam = "";
            if (request instanceof RepeatedlyRequestWrapper) {
                BufferedReader reader = request.getReader();
                jsonParam = IoUtil.read(reader);
            }
            LoggerUtil.WEB_LOGGER.debug(
                    "request parameters type=json, parameters={}", sanitize(jsonParam));
        } else {
            Map<String, String[]> parameterMap = request.getParameterMap();
            if (MapUtil.isNotEmpty(parameterMap)) {
                LoggerUtil.WEB_LOGGER.debug(
                        "request parameters type=query, parameters={}",
                        sanitize(JSONUtils.toJsonString(parameterMap)));
            }
        }
        return true;
    }

    /**
     * 空实现：请求完成日志统一在 {@link #afterCompletion} 输出，此处不做处理。
     *
     * @param request 当前请求
     * @param response 当前响应
     * @param handler 目标处理器
     * @param modelAndView 处理器返回的模型视图（REST 接口通常为 {@code null}）
     */
    @Override
    public void postHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            ModelAndView modelAndView) {
        // 请求完成日志统一在 afterCompletion 输出。
    }

    /**
     * 请求出口：按入口记录的起始时间算耗时并记录方法、URI、状态码与用户/租户标识；
     * 有异常或状态码 ≥500 记 error、≥400 记 warn、其余记 info。无论成败，
     * {@code finally} 中移除 MDC 的 {@code traceId} 并清理用户全局上下文。
     *
     * @param request 当前请求
     * @param response 当前响应，取其状态码
     * @param handler 目标处理器，未使用
     * @param ex 处理过程中抛出的异常；正常完成时为 {@code null}
     */
    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex) {
        try {
            Object startNanos = request.getAttribute(START_NANOS);
            long costMs =
                    startNanos instanceof Long
                            ? (System.nanoTime() - (Long) startNanos) / 1_000_000
                            : -1;
            String message =
                    "request completed method={}, uri={}, status={}, costMs={}, traceId={},"
                            + " userId={}, tenantId={}, error={}";
            Object[] args = {
                request.getMethod(),
                request.getRequestURI(),
                response.getStatus(),
                costMs,
                MDC.get(TRACE_ID),
                request.getAttribute(ACTOR_USER_ID),
                request.getAttribute(ACTOR_TENANT_ID),
                ex == null ? null : ex.getMessage()
            };
            if (ex != null || response.getStatus() >= 500) {
                LoggerUtil.ERROR_LOGGER.error(ex, message, args);
            } else if (response.getStatus() >= 400) {
                LoggerUtil.WEB_LOGGER.warn(message, args);
            } else {
                LoggerUtil.WEB_LOGGER.info(message, args);
            }
        } finally {
            MDC.remove(TRACE_ID);
            UserGlobalContext.clear();
        }
    }

    /**
     * 判断请求 {@code Content-Type} 是否以 {@code application/json} 开头（忽略大小写，
     * 允许带 charset 等后缀）。
     *
     * @param request 当前请求
     * @return 是 JSON 请求时为 {@code true}
     */
    private boolean isJsonRequest(HttpServletRequest request) {
        String contentType = request.getContentType();
        return contentType != null
                && contentType.regionMatches(
                        true,
                        0,
                        MediaType.APPLICATION_JSON_VALUE,
                        0,
                        MediaType.APPLICATION_JSON_VALUE.length());
    }

    String sanitize(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = SENSITIVE_VALUE_PATTERN.matcher(value);
        StringBuffer result = new StringBuffer(value.length());
        while (matcher.find()) {
            matcher.appendReplacement(
                    result,
                    Matcher.quoteReplacement(matcher.group(1) + maskValue(matcher.group(2))));
        }
        matcher.appendTail(result);
        String sanitized = result.toString();
        return sanitized.length() > MAX_LOG_VALUE_LENGTH
                ? sanitized.substring(0, MAX_LOG_VALUE_LENGTH) + "...(truncated)"
                : sanitized;
    }

    private static String maskValue(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return first + "***" + last;
            }
        }
        return "***";
    }
}
