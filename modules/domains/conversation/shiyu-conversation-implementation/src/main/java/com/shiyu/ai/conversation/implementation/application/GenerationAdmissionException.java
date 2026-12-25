package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.common.foundation.exception.BaseBizException;

/**
 * 生成准入被拒绝时抛出的异常，携带可透传给调用方的错误码（如配额不足）。
 *
 * <p>调用方据此回滚已创建的生成记录并返回限流响应（429），而非当作普通失败
 * 落终态。类型本身保留：准入拒绝需要与普通业务异常区分捕获（回滚 + 429），
 * 且 {@link #errorCode()} 与类名参与生成失败分类，不能用通用业务异常替代。
 * 整型码取 409 是为保持逃逸映射不变——收敛前它继承 IllegalStateException，
 * 未被调用方捕获时全局处理器映射 409；429 只由捕获它的调用方给出。
 */
public class GenerationAdmissionException extends BaseBizException {
    private static final long serialVersionUID = 1L;

    /** 准入拒绝的错误码，原样保留入参（可为空）。 */
    private final String errorCode;

    /**
     * 以准入拒绝错误码创建异常；错误码为空时异常消息回退为通用文案，但字段仍保留原值。
     *
     * @param errorCode 准入拒绝的错误码，可为空
     */
    public GenerationAdmissionException(String errorCode) {
        super(
                errorCode == null || errorCode.isBlank()
                        ? "generation admission denied"
                        : errorCode,
                409);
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
