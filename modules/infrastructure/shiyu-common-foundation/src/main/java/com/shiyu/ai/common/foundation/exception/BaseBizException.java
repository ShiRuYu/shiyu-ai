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

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * detailMessage 属性，保存当前对象中的业务数据或协作依赖。
     */
    private String detailMessage;

    /**
     * 编码，表示当前对象中的对应属性。
     */
    private Integer code;

    /**
     * {@code BaseBizException} 创建并初始化当前类型实例。
     */
    protected BaseBizException() {}

    /**
     * 执行 Base Biz 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     */
    protected BaseBizException(String message) {
        super(message);
    }

    /**
     * 执行 Base Biz 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     * @param code 用于定位或筛选目标业务对象的业务值。
     */
    protected BaseBizException(String message, Integer code) {
        super(message);
        this.code = code;
    }

    /**
     * 执行 Base Biz 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     * @param cause 引起本次异常的原因。
     */
    protected BaseBizException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * 执行 Base Biz 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param message 本次流程携带的事件或业务数据。
     * @param code 用于定位或筛选目标业务对象的业务值。
     * @param cause 引起本次异常的原因。
     */
    protected BaseBizException(String message, Integer code, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    /**
     * 查询 Base Biz 相关业务数据，并返回处理结果。
     *
     * @return 返回 Base Biz 相关操作生成的结果数据。
     */
    public String getDetailMessage() {
        return detailMessage;
    }

    /**
     * 更新或设置 Base Biz 相关业务数据，并返回处理结果。
     *
     * @param detailMessage 用于完成本次业务处理的 detailMessage 参数。
     * @return 返回 Base Biz 相关操作生成的结果数据。
     */
    public BaseBizException setDetailMessage(String detailMessage) {
        this.detailMessage = detailMessage;
        return this;
    }

    /**
     * 查询 Base Biz 相关业务数据，并返回处理结果。
     *
     * @return 返回 Base Biz 相关操作生成的结果数据。
     */
    public Integer getCode() {
        return code;
    }
}
