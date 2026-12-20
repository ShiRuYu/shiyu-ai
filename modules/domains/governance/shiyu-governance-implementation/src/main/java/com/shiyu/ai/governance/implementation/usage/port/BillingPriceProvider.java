package com.shiyu.ai.governance.implementation.usage.port;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 计费单价端口：为 LLM 调用提供按 token 计价的单价快照。
 *
 * <p>计费优先级最高，命中后不再用本地 {@code ModelPricing} 估算；
 * 无匹配定价时返回 null，调用方回退本地定价，仍无则费用记为未知。
 */
public interface BillingPriceProvider {
    /**
     * 查询指定平台 + 模型的当前计费单价快照。
     *
     * @param platform 平台编码
     * @param model 模型名
     * @return USD/token 口径的输入/输出单价及定价版本；无匹配定价时返回 null
     */
    PriceSnapshot price(String platform, String model);

    /**
     * 以 USD/token 为单位保存某个模型的一组输入、输出单价及其版本。
     */
    record PriceSnapshot(
            String platform,
            String model,
            BigDecimal promptPerToken,
            BigDecimal completionPerToken,
            String version) {
        public PriceSnapshot {
            Objects.requireNonNull(platform, "platform must not be null");
            Objects.requireNonNull(model, "model must not be null");
            Objects.requireNonNull(promptPerToken, "promptPerToken must not be null");
            Objects.requireNonNull(completionPerToken, "completionPerToken must not be null");
            if (promptPerToken.signum() < 0 || completionPerToken.signum() < 0) {
                throw new IllegalArgumentException("token prices must not be negative");
            }
        }
    }
}
