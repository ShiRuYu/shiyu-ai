package com.shiyu.ai.common.foundation.utils;

/**
 * Token 数量估算的唯一口径：中文约 1 token/1.5 字，其他字符约 1 token/4 字符。
 *
 * <p>算法沿用 model 模块 {@code LangChain4jEmbeddingService} 原有的中文感知估算（CJK 统一表意文字按
 * {@code U+4E00..U+9FFF} 识别），不再用 {@code length() / 4}——后者对中文低估约 2.7 倍，会让预算内塞进
 * 远超预算的中文记忆。memory 模块的记忆检索 token 预算与 model 模块的聊天引擎、DeepSeek 适配器、
 * 嵌入服务统一调这里；此前两模块各有一份逐字相同的副本，现已合二为一，下沉至此。
 */
public final class TokenEstimator {

    private TokenEstimator() {}

    /**
     * 估算文本的 Token 数量。
     *
     * @param text 待估算文本，null 或空串返回 0
     * @return 估算的 Token 数量
     */
    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) return 0;
        int chineseChars = 0;
        int otherChars = 0;
        for (char c : text.toCharArray()) {
            if (c >= 0x4E00 && c <= 0x9FFF) {
                chineseChars++;
            } else {
                otherChars++;
            }
        }
        return (int) Math.ceil(chineseChars / 1.5 + otherChars / 4.0);
    }
}
