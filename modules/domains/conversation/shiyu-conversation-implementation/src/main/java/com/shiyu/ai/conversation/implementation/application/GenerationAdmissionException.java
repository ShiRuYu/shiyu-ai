package com.shiyu.ai.conversation.implementation.application;

/**
 * 生成准入被拒绝时抛出的异常，携带可透传给调用方的错误码（如配额不足）。
 *
 * <p>调用方据此回滚已创建的生成记录并返回限流响应，而非当作普通失败落终态。
 */
public class GenerationAdmissionException extends IllegalStateException {
    private static final long serialVersionUID = 1L;

    /** 准入拒绝的错误码，原样保留入参（可为空）。 */
    private final String errorCode;

    /**
     * 以准入拒绝错误码创建异常；错误码为空时异常消息回退为通用文案，但字段仍保留原值。
     *
     * @param errorCode 准入拒绝的错误码，可为空
     */
    public GenerationAdmissionException(String errorCode) {
        super(errorCode == null || errorCode.isBlank() ? "generation admission denied" : errorCode);
        this.errorCode = errorCode;
    }

    /**
     * 返回准入拒绝的错误码。
     *
     * @return 构造时传入的错误码，可能为空
     */
    public String errorCode() {
        return errorCode;
    }
}
