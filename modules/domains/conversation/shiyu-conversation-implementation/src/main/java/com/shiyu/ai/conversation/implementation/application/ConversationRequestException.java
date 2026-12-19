package com.shiyu.ai.conversation.implementation.application;

/**
 * 会话请求在应用层被拒绝时抛出的异常，携带建议的 HTTP 状态码与拒绝原因。
 *
 * <p>应用层编排（幂等校验、回放判定、准入回滚）不依赖 Web 框架类型，控制器捕获本异常后
 * 按 {@link #status()} 与 {@link #reason()} 映射为 {@code ResponseStatusException}，
 * 对外状态码与原因文本与下沉前逐字一致。
 */
public class ConversationRequestException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** 建议的 HTTP 状态码（如 409 冲突、422 内容不合规、429 准入拒绝）。 */
    private final int status;

    /** 拒绝原因文本，控制器原样用作响应原因。 */
    private final String reason;

    /**
     * 创建会话请求拒绝异常。
     *
     * @param status 建议的 HTTP 状态码
     * @param reason 拒绝原因文本
     */
    public ConversationRequestException(int status, String reason) {
        super(reason);
        this.status = status;
        this.reason = reason;
    }

    /**
     * 创建带底层原因的会话请求拒绝异常。
     *
     * @param status 建议的 HTTP 状态码
     * @param reason 拒绝原因文本
     * @param cause 触发拒绝的底层异常（准入拒绝或幂等冲突）
     */
    public ConversationRequestException(int status, String reason, Throwable cause) {
        super(reason, cause);
        this.status = status;
        this.reason = reason;
    }

    /** 返回建议的 HTTP 状态码。 */
    public int status() {
        return status;
    }

    /** 返回拒绝原因文本。 */
    public String reason() {
        return reason;
    }
}
