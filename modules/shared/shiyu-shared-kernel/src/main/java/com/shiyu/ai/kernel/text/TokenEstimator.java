package com.shiyu.ai.kernel.text;

/**
 * Token 数量估算的唯一口径：中文约 1 token/1.5 字，其他字符约 1 token/4 字符。
 *
 * <p>算法沿用 model 模块 {@code LangChain4jEmbeddingService} 原有的中文感知估算（CJK 统一表意文字按
 * {@code U+4E00..U+9FFF} 识别），不用 {@code length() / 4}——后者对中文低估约 2.7 倍，会让预算内塞进
 * 远超预算的中文文本。全部调用方（记忆检索预算、聊天引擎、提示词拼装/预览、配额预留、上下文条目等）
 * 统一调这里，不再各写一份 chars/4。
 *
 * <p>实现放在 shared-kernel 而非 common-foundation：各 contract 模块只依赖 shared-kernel、须保持
 * framework-free，不能反向依赖带 Spring 的 foundation（foundation 本身依赖 shared-kernel）。
 * foundation 的 {@code com.shiyu.ai.common.foundation.utils.TokenEstimator} 是委托到这里的门面，
 * implementation 侧继续调 foundation 入口即可，算法只有这一份。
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

    /**
     * 把文本截断到 token 预算内：返回估算 token 数不超过预算的最长前缀。
     *
     * <p>与 {@link #estimateTokens} 同口径，替代旧的 {@code substring(0, budget * 4)}——后者对中文
     * 实际放行约 2.7 倍预算。预算非正时返回空串；文本本身在预算内时原样返回（null 按空串）。
     * 截断点落在代理对中间时回退一字符，不留孤代理。
     *
     * @param text 待截断文本，可为 null
     * @param tokenBudget token 预算
     * @return 预算内的最长前缀
     */
    public static String truncateToTokenBudget(String text, int tokenBudget) {
        if (text == null || text.isEmpty() || tokenBudget <= 0) return "";
        if (estimateTokens(text) <= tokenBudget) return text;
        // estimateTokens 对前缀长度单调不减，二分找满足预算的最长前缀。
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) >>> 1;
            if (estimateTokens(text.substring(0, mid)) <= tokenBudget) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        if (low > 0 && low < text.length() && Character.isHighSurrogate(text.charAt(low - 1))) {
            low--;
        }
        return text.substring(0, low);
    }
}
