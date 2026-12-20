package com.shiyu.ai.kernel.error;

/**
 * 访问被拒的领域异常：目标不存在或无权访问时统一抛出，避免泄露资源是否存在；
 * 调用方据类型与 code 把它与普通业务错误区分处理。
 */
public final class DomainAccessDeniedException extends DomainException {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 以稳定错误码与说明构造访问拒绝异常。
     *
     * @param code 机器可读错误码，非空非空白
     * @param message 面向调用方的拒绝说明
     */
    public DomainAccessDeniedException(String code, String message) {
        super(code, message);
    }
}
