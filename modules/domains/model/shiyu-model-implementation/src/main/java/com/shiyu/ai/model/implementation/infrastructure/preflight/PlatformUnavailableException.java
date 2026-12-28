package com.shiyu.ai.model.implementation.infrastructure.preflight;

import com.shiyu.ai.model.contract.model.ChatErrorCode;

import lombok.Getter;

/**
 * 对话前预检判定平台不可用时抛出的快速失败异常。
 *
 * <p>message 已组装为可直接返回前端展示的文案（平台名 + 失败原因），
 * 调用方不得再脱敏成笼统的 "model call failed"；errorCode 为稳定分类码，
 * 供接口响应与落库使用。预检失败不产生用量事件、不计配额。
 */
@Getter
public class PlatformUnavailableException extends IllegalStateException {

    /** 平台代码，如 OPENAI、OLLAMA。 */
    private final String platform;

    /** 稳定错误分类码。 */
    private final ChatErrorCode errorCode;

    /**
     * 创建平台不可用异常。
     *
     * @param platform 平台代码
     * @param reason 可展示的失败原因
     * @param errorCode 稳定错误分类
     */
    public PlatformUnavailableException(String platform, String reason, ChatErrorCode errorCode) {
        super("平台 " + platform + " 不可用：" + reason);
        this.platform = platform;
        this.errorCode = errorCode == null ? ChatErrorCode.PLATFORM_UNAVAILABLE : errorCode;
    }
}
