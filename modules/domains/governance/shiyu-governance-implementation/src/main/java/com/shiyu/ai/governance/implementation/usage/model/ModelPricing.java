package com.shiyu.ai.governance.implementation.usage.model;

import com.shiyu.ai.model.contract.model.PlatformCode;

/**
 * 单个模型的本地兜底定价，按每 1K token 计价。
 *
 * <p>计费时优先使用 {@code BillingPriceProvider} 的单价快照；无快照时才按
 * platform + model 在本地定价表中命中本对象估算费用，版本标记为
 * {@code local-model-pricing}。两者都缺失时费用记为未知（costKnown=false），
 * 而不是按 0 元计入总费用。
 */
public class ModelPricing {

    /** 模型所属平台编码，与 model 共同作为定价表键。 */
    private final String platform;
    /** 模型名，与 platform 共同作为定价表键。 */
    private final String model;
    /** 输入（prompt）单价，每 1K token 的价格。 */
    private final double inputPricePer1K; // 输入价格 (每1k tokens)
    /** 输出（completion）单价，每 1K token 的价格。 */
    private final double outputPricePer1K; // 输出价格 (每1k tokens)

    /**
     * 创建一条本地定价；构造时不校验单价非负，注册方需保证价格有效。
     *
     * @param platform 平台编码
     * @param model 模型名
     * @param inputPricePer1K 输入单价（每 1K token）
     * @param outputPricePer1K 输出单价（每 1K token）
     */
    public ModelPricing(
            String platform, String model, double inputPricePer1K, double outputPricePer1K) {
        this.platform = platform;
        this.model = model;
        this.inputPricePer1K = inputPricePer1K;
        this.outputPricePer1K = outputPricePer1K;
    }

    /**
     * 返回平台编码。
     *
     * @return 平台编码
     */
    public String getPlatform() {
        return platform;
    }

    /**
     * 返回模型名。
     *
     * @return 模型名
     */
    public String getModel() {
        return model;
    }

    /**
     * 返回输入单价（每 1K token）。
     *
     * @return 输入单价（每 1K token）
     */
    public double getInputPricePer1K() {
        return inputPricePer1K;
    }

    /**
     * 返回输出单价（每 1K token）。
     *
     * @return 输出单价（每 1K token）
     */
    public double getOutputPricePer1K() {
        return outputPricePer1K;
    }

    /** 计算费用 */
    public double calculateCost(int promptTokens, int completionTokens) {
        return (promptTokens / 1000.0 * inputPricePer1K)
                + (completionTokens / 1000.0 * outputPricePer1K);
    }

    /** 默认定价配置 */
    public static ModelPricing defaultOpenAI() {
        return new ModelPricing(PlatformCode.OPENAI.code(), "gpt-4o", 0.005, 0.015);
    }
}
