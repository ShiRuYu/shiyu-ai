package com.shiyu.ai.governance.contract;

/**
 * 配额预留请求：生成开始前按估算量预占，结算时以实际用量修正。
 *
 * @param estimatedPromptTokens 本次估算的 prompt token 数，非负；只预占输入侧，
 *     输出 token 在结算时入账
 * @param maxConcurrent 调用方自报的并发上限，非负；为 0 表示不自报，
 *     实际生效值取它与租户并发上限的较小者
 */
public record QuotaRequest(int estimatedPromptTokens, int maxConcurrent) {
    public QuotaRequest {
        if (estimatedPromptTokens < 0) {
            throw new IllegalArgumentException("estimatedPromptTokens must not be negative");
        }
        if (maxConcurrent < 0) {
            throw new IllegalArgumentException("maxConcurrent must not be negative");
        }
    }
}
