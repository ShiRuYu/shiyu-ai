package com.shiyu.ai.model.contract.model;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 生成/模型调用失败的稳定错误分类：落库 errorCode 只存本枚举的 code（或既有稳定码如
 * QUOTA_*、SERVICE_RESTART），不再存异常类名或自由文本 message；message 与
 * providerRequestId 进失败事件载荷。分类只依据异常类型名与 message 中的可判定信号
 * （HTTP 状态码、超时、连接、配置缺失、取消），判定不了归 INTERNAL_ERROR /
 * PROVIDER_FAILED，不猜测。
 */
public enum ChatErrorCode {
    /** 上游 401/403：凭据无效或无权限。 */
    UPSTREAM_AUTH,
    /** 上游 429：限流。 */
    UPSTREAM_RATE_LIMIT,
    /** 上游 400/404/422：请求或模型参数问题。 */
    UPSTREAM_BAD_REQUEST,
    /** 上游其他 4xx。 */
    UPSTREAM_CLIENT_ERROR,
    /** 上游 5xx。 */
    UPSTREAM_SERVER_ERROR,
    /** 上游 HTTP 失败但状态码不可判定。 */
    UPSTREAM_HTTP_ERROR,
    /** 上游调用超时。 */
    UPSTREAM_TIMEOUT,
    /** 上游连接失败（连接拒绝、DNS、IO）。 */
    UPSTREAM_UNAVAILABLE,
    /** 上游响应畸形、流提前结束或无可见内容。 */
    UPSTREAM_PROTOCOL_ERROR,
    /** 平台/模型/API Key 未配置或不可用。 */
    CONFIG_MISSING,
    /** 对话前预检判定平台不可用（探活失败，未进入生成）。 */
    PLATFORM_UNAVAILABLE,
    /** 调用被取消或中断。 */
    CANCELLED,
    /** 配额拒绝（具体码以 QUOTA_* 原样保留时用此兜底）。 */
    QUOTA_EXCEEDED,
    /** 并发修改冲突。 */
    CONFLICT,
    /** 请求参数校验失败。 */
    VALIDATION_ERROR,
    /** provider 侧失败但原因不可判定（只有笼统 message）。 */
    PROVIDER_FAILED,
    /** 本地内部错误。 */
    INTERNAL_ERROR;

    private static final Pattern HTTP_STATUS =
            Pattern.compile("(?i)(?:http|status(?: code)?)[^0-9]{0,12}([1-5][0-9]{2})\\b");
    private static final Set<String> PRESERVED =
            Set.of("SERVICE_RESTART", "MODEL_CANCELLED", "GENERATION_TERMINAL");

    /** 落库用的稳定码字符串。 */
    public String code() {
        return name();
    }

    /**
     * 归一化既有 errorCode：已是稳定码（本枚举、QUOTA_*、SERVICE_RESTART 等）原样保留；
     * 异常类名、自由文本等不稳定值按 message 重新分类。
     *
     * @param existing 既有 errorCode，可为空
     * @param message 失败 message，可为空
     * @return 稳定错误码
     */
    public static String normalize(String existing, String message) {
        if (existing != null && !existing.isBlank()) {
            String candidate = existing.trim();
            if (PRESERVED.contains(candidate) || candidate.startsWith("QUOTA_")) return candidate;
            for (ChatErrorCode value : values()) {
                if (value.name().equals(candidate)) return candidate;
            }
            if ("provider_failed".equals(candidate) || "MODEL_ERROR".equals(candidate)) {
                return classifyMessage(message).code();
            }
            if ("conversation_modified".equals(candidate)) return CONFLICT.code();
        }
        return classifyMessage(message != null && !message.isBlank() ? message : existing).code();
    }

    /**
     * 按异常链分类：逐层看类型名与 message，首个可判定信号胜出。
     *
     * @param error 失败异常，可为空
     * @return 稳定错误分类
     */
    public static ChatErrorCode classify(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String type = current.getClass().getSimpleName();
            String message = current.getMessage();
            if (type.equals("PlatformUnavailableException")) return PLATFORM_UNAVAILABLE;
            if (type.contains("Timeout") || type.contains("TimedOut")) return UPSTREAM_TIMEOUT;
            if (type.contains("Cancellation") || type.contains("Interrupted")) return CANCELLED;
            if (type.equals("ConnectException")
                    || type.equals("UnknownHostException")
                    || type.equals("SocketException")) return UPSTREAM_UNAVAILABLE;
            if (type.equals("GenerationAdmissionException")) {
                return message != null && message.startsWith("QUOTA_")
                        ? QUOTA_EXCEEDED
                        : classifyMessage(message);
            }
            Integer httpStatus = httpStatus(current);
            if (httpStatus != null) return fromHttpStatus(httpStatus);
            ChatErrorCode byMessage = classifyMessage(message);
            if (byMessage != PROVIDER_FAILED && byMessage != INTERNAL_ERROR) return byMessage;
            if (type.equals("IllegalArgumentException")) return VALIDATION_ERROR;
            if (current.getCause() == current) break;
        }
        return INTERNAL_ERROR;
    }

    /**
     * 按失败 message 分类：只认明确信号，笼统文案归 PROVIDER_FAILED。
     *
     * @param message 失败 message，可为空
     * @return 稳定错误分类
     */
    public static ChatErrorCode classifyMessage(String message) {
        if (message == null || message.isBlank()) return PROVIDER_FAILED;
        String text = message.toLowerCase(Locale.ROOT);
        if (text.startsWith("quota_") || text.contains("quota")) return QUOTA_EXCEEDED;
        Matcher status = HTTP_STATUS.matcher(message);
        if (status.find()) return fromHttpStatus(Integer.parseInt(status.group(1)));
        if (text.contains("unauthorized")
                || text.contains("invalid api key")
                || text.contains("authentication")) return UPSTREAM_AUTH;
        if (text.contains("rate limit") || text.contains("too many requests")) {
            return UPSTREAM_RATE_LIMIT;
        }
        if (text.contains("timed out") || text.contains("timeout")) return UPSTREAM_TIMEOUT;
        if (text.contains("cancelled") || text.contains("canceled") || text.contains("interrupted")) {
            return CANCELLED;
        }
        if (text.contains("connection refused")
                || text.contains("unknown host")
                || text.contains("connect timed")
                || text.contains("request failed")) return UPSTREAM_UNAVAILABLE;
        if (text.contains("not configured")
                || text.contains("is unavailable")
                || text.contains("no healthy model")
                || text.contains("api key")) return CONFIG_MISSING;
        if (text.contains("malformed")
                || text.contains("stream ended")
                || text.contains("no visible")
                || text.contains("empty response")) return UPSTREAM_PROTOCOL_ERROR;
        if (text.contains("conflict") || text.contains("modified")) return CONFLICT;
        if (text.contains("is required")
                || text.contains("cannot be empty")
                || text.contains("unsupported")) return VALIDATION_ERROR;
        return PROVIDER_FAILED;
    }

    /** 反射读取带 statusCode() 的上游 HTTP 异常（如 LangChain4j HttpException），契约层不依赖其类型。 */
    private static Integer httpStatus(Throwable error) {
        try {
            Object value = error.getClass().getMethod("statusCode").invoke(error);
            return value instanceof Number number && number.intValue() > 0 ? number.intValue() : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    private static ChatErrorCode fromHttpStatus(int status) {
        if (status == 401 || status == 403) return UPSTREAM_AUTH;
        if (status == 429) return UPSTREAM_RATE_LIMIT;
        if (status == 400 || status == 404 || status == 422) return UPSTREAM_BAD_REQUEST;
        if (status >= 400 && status < 500) return UPSTREAM_CLIENT_ERROR;
        if (status >= 500) return UPSTREAM_SERVER_ERROR;
        return UPSTREAM_HTTP_ERROR;
    }
}
