package com.shiyu.ai.common.foundation.exception;

import java.io.Serial;

/**
 * 业务异常的唯一根类型。
 *
 * <p>全仓业务异常都归到这一根之下：{@link ServiceException} 是通用业务异常，
 * {@link UtilException} 是工具类抛出的业务异常，{@code exception.base.BaseException}
 * 是带国际化消息码的业务异常。不要再新建直接继承 {@link RuntimeException} 的业务
 * 异常类型；调用方用 {@code catch (BaseBizException)} 即可接住全部业务异常，
 * 两个全局异常处理器也都按本类型分发。
 *
 * <p>错误码是业务码（整数，如 2001），只有当码本身就是 HTTP 状态码（400/401/403/
 * 404/409/422）时才参与 HTTP 状态映射；其余业务码不决定 HTTP 状态。
 * 消息由 {@link Throwable} 的 detailMessage 承载，不再用私有字段遮蔽父类消息。
 */
public abstract class BaseBizException extends RuntimeException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 补充的详细错误说明，可为空。 */
    private String detailMessage;

    /** 整型业务码，可为空；仅当本身为 HTTP 状态码时参与状态映射。 */
    private Integer code;

    /**
     * 无消息、无业务码构造，供子类自行填充。
     */
    protected BaseBizException() {}

    /**
     * 以面向调用方的错误消息构造，无业务码。
     *
     * @param message 错误消息
     */
    protected BaseBizException(String message) {
        super(message);
    }

    /**
     * 以错误消息与整型业务码构造。
     *
     * @param message 错误消息
     * @param code 业务码；仅当本身为 HTTP 状态码时参与 HTTP 状态映射
     */
    protected BaseBizException(String message, Integer code) {
        super(message);
        this.code = code;
    }

    /**
     * 以错误消息与根因构造，无业务码。
     *
     * @param message 错误消息
     * @param cause 引起本异常的底层异常
     */
    protected BaseBizException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * 以错误消息、整型业务码与根因构造。
     *
     * @param message 错误消息
     * @param code 业务码；仅当本身为 HTTP 状态码时参与 HTTP 状态映射
     * @param cause 引起本异常的底层异常
     */
    protected BaseBizException(String message, Integer code, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /** 补充的详细错误说明，未设置时为 null。 */
    public String getDetailMessage() {
        return detailMessage;
    }

    /**
     * 设置补充的详细错误说明。
     *
     * @param detailMessage 详细说明，可为 null
     * @return 本异常自身，便于链式抛出前赋值
     */
    public BaseBizException setDetailMessage(String detailMessage) {
        this.detailMessage = detailMessage;
        return this;
    }

    /** 整型业务码，未设置时为 null。 */
    public Integer getCode() {
        return code;
    }
}
