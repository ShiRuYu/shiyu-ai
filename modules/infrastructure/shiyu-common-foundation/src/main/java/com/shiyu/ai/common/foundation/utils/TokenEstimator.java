package com.shiyu.ai.common.foundation.utils;

/**
 * Token 数量估算入口（implementation 侧）：中文约 1 token/1.5 字，其他字符约 1 token/4 字符。
 *
 * <p>算法唯一实现在 shared-kernel 的 {@code com.shiyu.ai.kernel.text.TokenEstimator}——contract
 * 模块只依赖 shared-kernel、须保持 framework-free，不能依赖带 Spring 的 foundation，故实现下沉
 * kernel，foundation 依赖方向不变（foundation → shared-kernel）。本类只是委托门面，保留既有
 * 调用方（memory 记忆检索预算、model 聊天引擎/DeepSeek 适配器/嵌入服务及各 implementation
 * 的提示词估算）的入口不变；contract 侧直接调 kernel 同名类，两边口径一致。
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
        return com.shiyu.ai.kernel.text.TokenEstimator.estimateTokens(text);
    }

    /**
     * 把文本截断到 token 预算内：返回估算 token 数不超过预算的最长前缀，与估算同口径。
     *
     * @param text 待截断文本，可为 null
     * @param tokenBudget token 预算，非正时返回空串
     * @return 预算内的最长前缀
     */
    public static String truncateToTokenBudget(String text, int tokenBudget) {
        return com.shiyu.ai.kernel.text.TokenEstimator.truncateToTokenBudget(text, tokenBudget);
    }
}
