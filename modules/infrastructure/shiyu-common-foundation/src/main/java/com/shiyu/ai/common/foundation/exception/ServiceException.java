package com.shiyu.ai.common.foundation.exception;

import java.io.Serial;

/**
 * 通用业务异常，全仓最常用的业务异常类型。
 *
 * <p>消息与整型业务码见父类 {@link BaseBizException}：消息直接写文本，业务码只有当
 * 其本身就是 HTTP 状态码时才参与 HTTP 状态映射。
 */
public final class ServiceException extends BaseBizException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    public ServiceException() {}

    /**
     * 以错误消息构造，无业务码。
     *
     * @param message 面向调用方的错误消息
     */
    public ServiceException(String message) {
        super(message);
    }

    /**
     * 以错误消息与整型业务码构造。
     *
     * @param message 面向调用方的错误消息
     * @param code 业务码；仅当本身为 HTTP 状态码时参与 HTTP 状态映射
     */
    public ServiceException(String message, Integer code) {
        super(message, code);
    }

    /**
     * 以错误消息与根因构造，无业务码。
     *
     * @param message 面向调用方的错误消息
     * @param cause 引起本异常的底层异常
     */
    public ServiceException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * 以错误消息、整型业务码与根因构造。
     *
     * <p>供原先自建「状态码 + 原因 + cause」同构异常的调用方直接改用本类型，
     * 如会话请求拒绝以 HTTP 状态为业务码抛出，全局处理器按码映射状态。
     *
     * @param message 面向调用方的错误消息
     * @param code 业务码；仅当本身为 HTTP 状态码时参与 HTTP 状态映射
     * @param cause 引起本异常的底层异常
     */
    public ServiceException(String message, Integer code, Throwable cause) {
        super(message, code, cause);
    }
}
