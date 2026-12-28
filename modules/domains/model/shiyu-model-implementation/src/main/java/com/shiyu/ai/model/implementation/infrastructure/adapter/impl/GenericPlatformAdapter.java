package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import com.shiyu.ai.model.implementation.infrastructure.adapter.AbstractModelAdapter;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.chat.cancellation.CancellableJdkHttpClientBuilder;
import com.shiyu.ai.model.implementation.infrastructure.preflight.HttpPlatformProbe;
import com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformProbeResult;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;

/**
 * OpenAI 兼容协议的通用平台适配器：以 OpenAiChatModel/OpenAiStreamingChatModel
 * 连接任意兼容端点（OpenAI、OpenRouter、硅基流动等），平台差异只在代码、地址与凭据。
 *
 * <p>固定参数：temperature 0.7、maxTokens 4096、超时 60 秒、返回 thinking、
 * 允许并行工具调用；流式客户端可取消。API Key 未配置时建模型抛
 * IllegalStateException（带平台与模型名），不再返回 null 让上层猜原因。
 */
@Slf4j
public class GenericPlatformAdapter extends AbstractModelAdapter {

    /**
     * 平台代码，用作 ModelManager 注册表键。
     */
    private final String platformType;
    /**
     * OpenAI 兼容端点的 Base URL。
     */
    private final String baseUrl;
    /**
     * 平台 API Key；为空时适配器不可用。
     */
    private final String apiKey;
    /**
     * 平台默认模型名，可为 null。
     */
    private final String defaultModel;
    /**
     * 同步模型最大重试次数，已夹紧到 0..8。
     */
    private final int maxRetries;

    /**
     * 以默认重试次数 3 创建通用适配器。
     *
     * @param platformType 平台代码
     * @param baseUrl OpenAI 兼容端点的 Base URL
     * @param apiKey 平台 API Key
     * @param defaultModel 平台默认模型名，可为 null
     */
    public GenericPlatformAdapter(
            String platformType, String baseUrl, String apiKey, String defaultModel) {
        this(platformType, baseUrl, apiKey, defaultModel, 3);
    }

    /**
     * 创建通用适配器；重试次数夹紧到 0..8，避免配置异常导致无限重试。
     *
     * @param platformType 平台代码
     * @param baseUrl OpenAI 兼容端点的 Base URL
     * @param apiKey 平台 API Key
     * @param defaultModel 平台默认模型名，可为 null
     * @param maxRetries 同步模型最大重试次数，超出 0..8 时取边界值
     */
    public GenericPlatformAdapter(
            String platformType,
            String baseUrl,
            String apiKey,
            String defaultModel,
            int maxRetries) {
        this.platformType = platformType;
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.defaultModel = defaultModel;
        this.maxRetries = Math.max(0, Math.min(maxRetries, 8));
        log.info("{} Adapter 初始化成功，baseUrl: {}", platformType, baseUrl);
    }

    /**
     * 返回构造时传入的平台代码。
     *
     * @return 平台代码
     */
    @Override
    public String getPlatformType() {
        return platformType;
    }

    /**
     * 用适配器自身地址与凭据构建同步 OpenAI 兼容模型（温度 0.7、maxTokens 4096、超时 60 秒）。
     *
     * @param modelName 已解析的模型名
     * @return 同步聊天模型
     * @throws IllegalStateException API Key 未配置时抛出，消息带平台与模型名
     */
    @Override
    protected ChatModel createChatModel(String modelName) {
        if (!isApiKeyConfigured(apiKey)) {
            log.warn("{} API Key 未配置，无法创建模型 {}", platformType, modelName);
            throw new IllegalStateException(
                    platformType + " API key is not configured for model " + modelName);
        }
        OpenAiChatModel.OpenAiChatModelBuilder builder =
                OpenAiChatModel.builder()
                        .baseUrl(baseUrl)
                        .apiKey(apiKey)
                        .modelName(modelName)
                        .temperature(0.7)
                        .maxTokens(4096)
                        .returnThinking(true)
                        .timeout(Duration.ofSeconds(60))
                        .maxRetries(maxRetries)
                        .parallelToolCalls(true);
        return builder.build();
    }

    /**
     * 用适配器自身地址与凭据构建流式 OpenAI 兼容模型，HTTP 客户端支持取消，工具调用 id 累积拼接。
     *
     * @param modelName 已解析的模型名
     * @return 流式聊天模型
     * @throws IllegalStateException API Key 未配置时抛出，消息带平台与模型名
     */
    @Override
    protected StreamingChatModel createStreamingChatModel(String modelName) {
        if (!isApiKeyConfigured(apiKey)) {
            log.warn("{} API Key 未配置，无法创建模型 {}", platformType, modelName);
            throw new IllegalStateException(
                    platformType + " API key is not configured for model " + modelName);
        }
        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder =
                OpenAiStreamingChatModel.builder()
                        .httpClientBuilder(new CancellableJdkHttpClientBuilder())
                        .baseUrl(baseUrl)
                        .apiKey(apiKey)
                        .modelName(modelName)
                        .temperature(0.7)
                        .maxTokens(4096)
                        .returnThinking(true)
                        .timeout(Duration.ofSeconds(60))
                        .accumulateToolCallId(true)
                        .parallelToolCalls(true);
        return builder.build();
    }

    /**
     * 返回构造时传入的默认模型名。
     *
     * @return 默认模型名，未配置时为 null
     */
    @Override
    public String getDefaultModelName() {
        return defaultModel;
    }

    /**
     * API Key 已配置即视为可用（不探活端点）。
     *
     * @return API Key 非空时为 true
     */
    @Override
    public boolean isAvailable() {
        return isApiKeyConfigured(apiKey);
    }

    /**
     * 对话前探活：GET 平台 /models 端点验连通与凭据，不触发模型生成。
     *
     * @param timeout 单次探活超时
     * @return 探活结果
     */
    @Override
    public PlatformProbeResult probeConnectivity(Duration timeout) {
        return HttpPlatformProbe.probeOpenAiCompatible(baseUrl, apiKey, timeout);
    }

    /**
     * 探活缓存指纹：地址与凭据哈希，配置变更即失效，不含凭据明文。
     *
     * @return 连接配置指纹
     */
    @Override
    public String probeFingerprint() {
        return baseUrl + "|" + (apiKey == null ? 0 : apiKey.hashCode());
    }

    /**
     * 按动态配置的地址、凭据、温度与 maxTokens 构建同步模型；配置重试次数为空时用适配器默认值，否则夹紧到 0..8。
     *
     * @param config 动态平台配置
     * @param modelName 要创建的模型名
     * @return 同步聊天模型
     * @throws IllegalStateException 配置未带 API Key 时抛出，消息带平台与模型名
     */
    @Override
    protected ChatModel createChatModelWithConfig(PlatformConfig config, String modelName) {
        if (!config.isApiKeyConfigured()) {
            log.warn(
                    "{} 动态配置 API Key 未配置，无法创建模型 {}", platformType, modelName);
            throw new IllegalStateException(
                    platformType
                            + " API key is not configured in platform config for model "
                            + modelName);
        }
        OpenAiChatModel.OpenAiChatModelBuilder builder =
                OpenAiChatModel.builder()
                        .baseUrl(config.getBaseUrl())
                        .apiKey(config.getApiKey())
                        .modelName(modelName)
                        .temperature(config.getTemperature())
                        .maxTokens(config.getMaxTokens())
                        .returnThinking(true)
                        .timeout(Duration.ofSeconds(60))
                        .maxRetries(
                                config.getMaxRetries() == null
                                        ? maxRetries
                                        : Math.max(0, Math.min(config.getMaxRetries(), 8)))
                        .parallelToolCalls(true);
        return builder.build();
    }

    /**
     * 按动态配置的地址、凭据、温度与 maxTokens 构建流式模型，HTTP 客户端支持取消。
     *
     * @param config 动态平台配置
     * @param modelName 要创建的模型名
     * @return 流式聊天模型
     * @throws IllegalStateException 配置未带 API Key 时抛出，消息带平台与模型名
     */
    @Override
    protected StreamingChatModel createStreamingChatModelWithConfig(
            PlatformConfig config, String modelName) {
        if (!config.isApiKeyConfigured()) {
            log.warn(
                    "{} 动态配置 API Key 未配置，无法创建模型 {}", platformType, modelName);
            throw new IllegalStateException(
                    platformType
                            + " API key is not configured in platform config for model "
                            + modelName);
        }
        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder =
                OpenAiStreamingChatModel.builder()
                        .httpClientBuilder(new CancellableJdkHttpClientBuilder())
                        .baseUrl(config.getBaseUrl())
                        .apiKey(config.getApiKey())
                        .modelName(modelName)
                        .temperature(config.getTemperature())
                        .maxTokens(config.getMaxTokens())
                        .returnThinking(true)
                        .timeout(Duration.ofSeconds(60))
                        .accumulateToolCallId(true)
                        .parallelToolCalls(true);
        return builder.build();
    }
}
