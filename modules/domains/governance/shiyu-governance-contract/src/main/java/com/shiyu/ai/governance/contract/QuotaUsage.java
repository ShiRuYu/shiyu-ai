package com.shiyu.ai.governance.contract;

/**
 * 配额结算用量：生成结束时上报的实际 token 消耗，两项均非负。
 *
 * @param inputTokens 实际输入 token 数；为 0 时结算侧以预留时的估算值兜底
 * @param outputTokens 实际输出 token 数
 */
public record QuotaUsage(int inputTokens, int outputTokens) {
    public QuotaUsage {
        if (inputTokens < 0 || outputTokens < 0) {
            throw new IllegalArgumentException("settled token counts must not be negative");
        }
    }
}
