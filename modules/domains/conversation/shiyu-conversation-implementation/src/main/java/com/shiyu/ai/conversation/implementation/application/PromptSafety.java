package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.common.foundation.utils.TokenEstimator;

import java.util.regex.Pattern;

/**
 * 提示词外发前的脱敏与粗略 token 估算工具，供预览展示与配额预留估算使用。
 */
public final class PromptSafety {
    private static final Pattern SECRET =
            Pattern.compile(
                    "(?i)(authorization|api[-_ ]?key|cookie|tool[-_"
                        + " ]?key)\\s*[:=]\\s*(?:Bearer\\s+)?[^,;\\s]+|Bearer\\s+[A-Za-z0-9._~+/=-]+",
                    Pattern.MULTILINE);

    private PromptSafety() {}

    /**
     * 把文本中形如 Authorization/api-key/cookie/tool-key 赋值及 Bearer 令牌的片段替换为
     * {@code [REDACTED]}，避免密钥随提示词预览或日志外泄。
     *
     * @param value 待脱敏文本，可为空
     * @return 脱敏后的文本；入参为空时原样返回空
     */
    public static String redact(String value) {
        return value == null ? null : SECRET.matcher(value).replaceAll("[REDACTED]");
    }

    /**
     * 按 TokenEstimator 中文感知口径粗估文本长度，仅用于预览与配额预留，不作精确计量。
     *
     * @param value 待估算文本，可为空
     * @return 估算 token 数；空或空白文本为 0，非空至少为 1
     */
    public static long estimateTokens(String value) {
        return value == null || value.isBlank()
                ? 0
                : Math.max(1, TokenEstimator.estimateTokens(value));
    }
}
