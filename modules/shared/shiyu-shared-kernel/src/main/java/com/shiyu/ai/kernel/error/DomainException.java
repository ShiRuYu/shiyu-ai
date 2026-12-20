package com.shiyu.ai.kernel.error;

import java.util.Objects;

/**
 * 领域业务异常基类：携带稳定、机器可读的 code（非空非空白）供上层映射响应，
 * message 为可读说明；未受检异常，业务层直接抛出。
 */
public class DomainException extends RuntimeException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 稳定错误码，构造时校验非空非空白。
     */
    private final String code;

    /**
     * 以错误码与说明构造领域异常。
     *
     * @param code 机器可读错误码，非空非空白
     * @param message 面向调用方的错误说明
     */
    public DomainException(String code, String message) {
        super(message);
        this.code = requireCode(code);
    }

    /**
     * 以错误码与说明构造领域异常，并保留底层 cause 供排查。
     *
     * @param code 机器可读错误码，非空非空白
     * @param message 面向调用方的错误说明
     * @param cause 触发本异常的底层异常
     */
    public DomainException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = requireCode(code);
    }

    /**
     * 返回构造时校验过的稳定错误码。
     *
     * @return 机器可读错误码
     */
    public final String code() {
        return code;
    }

    private static String requireCode(String code) {
        Objects.requireNonNull(code, "code must not be null");
        if (code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        return code;
    }
}
