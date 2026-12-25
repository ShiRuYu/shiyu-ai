package com.shiyu.ai.common.foundation.exception;

import com.shiyu.ai.kernel.error.DomainException;

import java.io.Serial;

/**
 * foundation 业务异常分支的根类型，挂在 kernel {@link DomainException} 之下。
 *
 * <p>全仓异常只有一棵树，树根是 kernel 的 {@link DomainException}（contract
 * 模块只能依赖 kernel，foundation 又依赖 kernel，所以根只能在 kernel）：
 * {@link ServiceException} 是通用业务异常，{@link UtilException} 是工具类
 * 抛出的业务异常，{@code exception.base.BaseException} 是带国际化消息码的
 * 业务异常，各域自建业务异常也继承本类（或直接继承 {@link DomainException}）。
 * 不要再新建直接继承 {@link RuntimeException} 的业务异常类型；调用方用
 * {@code catch (BaseBizException)} 接住 foundation 分支、用
 * {@code catch (DomainException)} 接住全仓业务与信号异常。
 *
 * <p>错误码是业务码（整数，如 2001），只有当码本身就是 HTTP 状态码（400/401/403/
 * 404/409/422/429）时才参与 HTTP 状态映射；其余业务码不决定 HTTP 状态。
 * 父类的字符串 {@link #code()} 由整型码派生：有整型码时为其十进制文本，
 * 无整型码时为 {@code BIZ_ERROR}，保证树根「code 非空」的约定在本分支也成立；
 * HTTP 映射仍只看整型 {@link #getCode()}，与收敛前逐项一致。
 * 消息由 {@link Throwable} 的 detailMessage 承载，不再用私有字段遮蔽父类消息。
 */
public abstract class BaseBizException extends DomainException {

    /** 无整型业务码时父类字符串 code 的兜底值。 */
    public static final String DEFAULT_CODE = "BIZ_ERROR";

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 补充的详细错误说明，可为空。 */
    private String detailMessage;

    /** 整型业务码，可为空；仅当本身为 HTTP 状态码时参与状态映射。 */
    private Integer code;

    /**
     * 无消息、无业务码构造，供子类自行填充。
     */
    protected BaseBizException() {
        super(DEFAULT_CODE, null);
    }

    /**
     * 以面向调用方的错误消息构造，无业务码。
     *
     * @param message 错误消息
     */
    protected BaseBizException(String message) {
        super(DEFAULT_CODE, message);
    }

    /**
     * 以错误消息与整型业务码构造。
     *
     * @param message 错误消息
     * @param code 业务码；仅当本身为 HTTP 状态码时参与 HTTP 状态映射
     */
    protected BaseBizException(String message, Integer code) {
        super(domainCode(code), message);
        this.code = code;
    }

    /**
     * 以错误消息与根因构造，无业务码。
     *
     * @param message 错误消息
     * @param cause 引起本异常的底层异常
     */
    protected BaseBizException(String message, Throwable cause) {
        super(DEFAULT_CODE, message, cause);
    }

    /**
     * 以错误消息、整型业务码与根因构造。
     *
     * @param message 错误消息
     * @param code 业务码；仅当本身为 HTTP 状态码时参与 HTTP 状态映射
     * @param cause 引起本异常的底层异常
     */
    protected BaseBizException(String message, Integer code, Throwable cause) {
        super(domainCode(code), message, cause);
        this.code = code;
    }

    /** 整型码派生父类字符串 code：无码兜底 {@link #DEFAULT_CODE}。 */
    private static String domainCode(Integer code) {
        return code == null ? DEFAULT_CODE : String.valueOf(code);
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
