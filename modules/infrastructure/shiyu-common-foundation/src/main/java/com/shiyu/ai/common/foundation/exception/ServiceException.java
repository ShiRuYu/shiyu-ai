package com.shiyu.ai.common.foundation.exception;

import java.io.Serial;

/**
 * 通用业务异常，全仓最常用的业务异常类型。
 *
 * <p>消息与整型业务码见父类 {@link BaseBizException}：消息直接写文本，业务码只有当
 * 其本身就是 HTTP 状态码时才参与 HTTP 状态映射。
 */
public final class ServiceException extends BaseBizException {

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
    @Serial private static final long serialVersionUID = 1L;

    public ServiceException() {}

    /**
     * 执行 Service 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     */
    public ServiceException(String message) {
        super(message);
    }

    /**
     * 执行 Service 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     * @param code 用于定位或筛选目标业务对象的业务值。
     */
    public ServiceException(String message, Integer code) {
        super(message, code);
    }

    /**
     * 执行 Service 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     * @param cause 引起本次异常的原因。
     */
    public ServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
