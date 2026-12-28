package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import com.shiyu.ai.model.contract.model.PlatformCode;
import com.shiyu.ai.model.contract.model.PlatformAdapterType;
import com.shiyu.ai.model.implementation.infrastructure.adapter.AbstractModelAdapter;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.chat.cancellation.CancellableJdkHttpClientBuilder;
import com.shiyu.ai.model.implementation.infrastructure.preflight.HttpPlatformProbe;
import com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformProbeResult;

import java.time.Duration;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaStreamingChatModel;

import lombok.extern.slf4j.Slf4j;

/**
 * Ollama 本地模型适配器：连接本机或内网 Ollama 服务，无需 API Key，
 * 可用性只看 Base URL 是否配置。
 *
 * <p>动态配置按 adapterType=OLLAMA 校验（不看 platformType），
 * 以便任意平台代码只要协议为 Ollama 即可走本适配器。
 */
@Slf4j
public class OllamaPlatformAdapter extends AbstractModelAdapter {

    /**
     * Ollama 服务地址，默认 http://localhost:11434。
     */
    private final String baseUrl;
    /**
     * 默认模型名，默认 gemma3:4b。
     */
    private final String defaultModel;
    /**
     * 采样温度，默认 0.7。
     */
    private final double temperature;
    /**
     * 同步模型最大重试次数，默认 3。
     */
    private final int maxRetries;

    /**
     * 创建 Ollama 适配器；任一参数为 null 时取默认值（地址 localhost:11434、模型 gemma3:4b、温度 0.7、重试 3）。
     *
     * @param baseUrl Ollama 服务地址，可为 null
     * @param defaultModel 默认模型名，可为 null
     * @param temperature 采样温度，可为 null
     * @param maxRetries 同步模型最大重试次数，可为 null
     */
    public OllamaPlatformAdapter(
            String baseUrl, String defaultModel, Double temperature, Integer maxRetries) {
        this.baseUrl = baseUrl != null ? baseUrl : "http://localhost:11434";
        this.defaultModel = defaultModel != null ? defaultModel : "gemma3:4b";
        this.temperature = temperature != null ? temperature : 0.7;
        this.maxRetries = maxRetries != null ? maxRetries : 3;
        log.info(
                "Ollama Adapter 初始化成功，baseUrl: {}, defaultModel: {}",
                this.baseUrl,
                this.defaultModel);
    }

    /**
     * 固定返回 OLLAMA 平台代码。
     *
     * @return OLLAMA 平台代码
     */
    @Override
    public String getPlatformType() {
        return PlatformCode.OLLAMA.code();
    }

    /**
     * 用适配器自身地址、温度与重试次数构建同步 Ollama 模型。
     *
     * @param modelName 已解析的模型名
     * @return 同步聊天模型
     * @throws IllegalStateException Base URL 未配置时抛出，消息带模型名
     */
    @Override
    protected ChatModel createChatModel(String modelName) {
        if (!isBaseUrlConfigured(baseUrl)) {
            log.warn("Ollama Base URL 未配置，无法创建模型 {}", modelName);
            throw new IllegalStateException(
                    "OLLAMA base URL is not configured for model " + modelName);
        }
        return OllamaChatModel.builder()
                .baseUrl(baseUrl)
                .modelName(modelName)
                .temperature(temperature)
                .maxRetries(maxRetries)
                .build();
    }

    /**
     * 用适配器自身地址与温度构建流式 Ollama 模型，HTTP 客户端支持取消。
     *
     * @param modelName 已解析的模型名
     * @return 流式聊天模型
     * @throws IllegalStateException Base URL 未配置时抛出，消息带模型名
     */
    @Override
    protected StreamingChatModel createStreamingChatModel(String modelName) {
        if (!isBaseUrlConfigured(baseUrl)) {
            log.warn("Ollama Base URL 未配置，无法创建模型 {}", modelName);
            throw new IllegalStateException(
                    "OLLAMA base URL is not configured for model " + modelName);
        }
        return OllamaStreamingChatModel.builder()
                .httpClientBuilder(new CancellableJdkHttpClientBuilder())
                .baseUrl(baseUrl)
                .modelName(modelName)
                .temperature(temperature)
                .build();
    }

    /**
     * 返回默认模型名（构造时为空已回退 gemma3:4b）。
     *
     * @return 默认模型名
     */
    @Override
    public String getDefaultModelName() {
        return defaultModel;
    }

    /**
     * Base URL 已配置即视为可用（不探活 Ollama 服务）。
     *
     * @return Base URL 非空时为 true
     */
    @Override
    public boolean isAvailable() {
        return isBaseUrlConfigured(baseUrl);
    }

    /**
     * 对话前探活：GET Ollama /api/tags 确认本地服务已启动，不触发模型生成。
     *
     * @param timeout 单次探活超时
     * @return 探活结果
     */
    @Override
    public PlatformProbeResult probeConnectivity(Duration timeout) {
        return HttpPlatformProbe.probeOllama(baseUrl, timeout);
    }

    /**
     * 探活缓存指纹：服务地址，地址变更即失效。
     *
     * @return 连接配置指纹
     */
    @Override
    public String probeFingerprint() {
        return String.valueOf(baseUrl);
    }

    /**
     * 按协议类型校验动态配置：adapterType 解析为 OLLAMA 才通过，不比对 platformType。
     *
     * @param config 待校验的平台配置
     * @return adapterType 为 OLLAMA 时为 true
     */
    @Override
    protected boolean validateConfig(PlatformConfig config) {
        return PlatformAdapterType.OLLAMA == PlatformAdapterType.parse(config.getAdapterType());
    }

    /**
     * 按动态配置的地址、温度与重试次数构建同步 Ollama 模型。
     *
     * @param config 动态平台配置
     * @param modelName 要创建的模型名
     * @return 同步聊天模型
     * @throws IllegalStateException 配置未带 Base URL 时抛出，消息带模型名
     */
    @Override
    protected ChatModel createChatModelWithConfig(PlatformConfig config, String modelName) {
        if (!config.isBaseUrlConfigured()) {
            log.warn(
                    "Ollama 动态配置 Base URL 未配置，无法创建模型 {}", modelName);
            throw new IllegalStateException(
                    "OLLAMA base URL is not configured in platform config for model "
                            + modelName);
        }
        return OllamaChatModel.builder()
                .baseUrl(config.getBaseUrl())
                .modelName(modelName)
                .temperature(config.getTemperature())
                .maxRetries(config.getMaxRetries())
                .build();
    }

    /**
     * 按动态配置的地址与温度构建流式 Ollama 模型，HTTP 客户端支持取消。
     *
     * @param config 动态平台配置
     * @param modelName 要创建的模型名
     * @return 流式聊天模型
     * @throws IllegalStateException 配置未带 Base URL 时抛出，消息带模型名
     */
    @Override
    protected StreamingChatModel createStreamingChatModelWithConfig(
            PlatformConfig config, String modelName) {
        if (!config.isBaseUrlConfigured()) {
            log.warn(
                    "Ollama 动态配置 Base URL 未配置，无法创建模型 {}", modelName);
            throw new IllegalStateException(
                    "OLLAMA base URL is not configured in platform config for model "
                            + modelName);
        }
        return OllamaStreamingChatModel.builder()
                .httpClientBuilder(new CancellableJdkHttpClientBuilder())
                .baseUrl(config.getBaseUrl())
                .modelName(modelName)
                .temperature(config.getTemperature())
                .build();
    }
}
