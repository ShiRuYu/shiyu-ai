package com.shiyu.ai.model.implementation.infrastructure.adapter.config;

import com.shiyu.ai.model.contract.model.PlatformCode;
import com.shiyu.ai.model.contract.model.PlatformAdapterType;
import lombok.Data;

/**
 * 一次模型调用所用的平台连接配置：平台/适配器类型、地址、凭据与生成参数。
 *
 * <p>由租户平台行或调用方动态组装后传给适配器创建模型实例；默认值：
 * adapterType 为 OPENAI_COMPATIBLE、temperature 0.7、maxTokens 4096、maxRetries 3。
 */
@Data
public class PlatformConfig {

    /**
     * 平台代码，如 OPENAI、DEEPSEEK、OLLAMA；动态配置校验时须与适配器平台一致。
     */
    private String platformType;
    /**
     * 适配器协议类型（OPENAI_COMPATIBLE / OLLAMA），决定用哪种客户端构建模型。
     */
    private String adapterType = "OPENAI_COMPATIBLE";
    /**
     * 平台 API Base URL；Ollama 为本地服务地址。
     */
    private String baseUrl;
    /**
     * 平台 API Key；Ollama 本地调用不需要。
     */
    private String apiKey;
    /**
     * 默认模型名；调用未指定模型时使用。
     */
    private String modelName;
    /**
     * 采样温度，默认 0.7。
     */
    private Double temperature = 0.7;
    /**
     * 单次生成最大 token 数，默认 4096。
     */
    private Integer maxTokens = 4096;
    /**
     * 请求最大重试次数，默认 3；通用适配器会夹紧到 0..8。
     */
    private Integer maxRetries = 3;

    /**
     * 创建空配置，各字段取类默认值，之后经 setter 填充。
     */
    public PlatformConfig() {}

    /**
     * 按平台代码推导适配器类型后创建配置：OLLAMA 平台用 OLLAMA 适配器，其余用 OPENAI_COMPATIBLE。
     *
     * @param platformType 平台代码
     * @param baseUrl 平台 API Base URL
     * @param apiKey 平台 API Key
     * @param modelName 默认模型名
     * @param temperature 采样温度
     * @param maxTokens 单次生成最大 token 数
     * @param maxRetries 请求最大重试次数
     */
    public PlatformConfig(
            String platformType,
            String baseUrl,
            String apiKey,
            String modelName,
            Double temperature,
            Integer maxTokens,
            Integer maxRetries) {
        this(
                platformType,
                PlatformCode.OLLAMA.matches(platformType) ? PlatformAdapterType.OLLAMA.name() : PlatformAdapterType.OPENAI_COMPATIBLE.name(),
                baseUrl,
                apiKey,
                modelName,
                temperature,
                maxTokens,
                maxRetries);
    }

    /**
     * 以显式适配器类型创建配置，字段原样保存，不做校验或默认值填充。
     *
     * @param platformType 平台代码
     * @param adapterType 适配器协议类型（OPENAI_COMPATIBLE / OLLAMA）
     * @param baseUrl 平台 API Base URL
     * @param apiKey 平台 API Key
     * @param modelName 默认模型名
     * @param temperature 采样温度
     * @param maxTokens 单次生成最大 token 数
     * @param maxRetries 请求最大重试次数
     */
    public PlatformConfig(
            String platformType,
            String adapterType,
            String baseUrl,
            String apiKey,
            String modelName,
            Double temperature,
            Integer maxTokens,
            Integer maxRetries) {
        this.platformType = platformType;
        this.adapterType = adapterType;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.modelName = modelName;
        this.temperature = temperature;
        this.maxTokens = maxTokens;
        this.maxRetries = maxRetries;
    }

    /**
     * 判断 API Key 是否已配置（非 null 且去空白后非空），通用适配器据此决定能否建模型。
     *
     * @return 已配置时为 true
     */
    public boolean isApiKeyConfigured() {
        return apiKey != null && !apiKey.trim().isEmpty();
    }

    /**
     * 判断 Base URL 是否已配置（非 null 且去空白后非空），Ollama 适配器据此决定能否建模型。
     *
     * @return 已配置时为 true
     */
    public boolean isBaseUrlConfigured() {
        return baseUrl != null && !baseUrl.trim().isEmpty();
    }
}
