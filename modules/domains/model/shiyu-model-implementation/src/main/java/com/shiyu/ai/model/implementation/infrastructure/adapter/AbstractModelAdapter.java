package com.shiyu.ai.model.implementation.infrastructure.adapter;

import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import com.github.benmanes.caffeine.cache.Cache;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.TimeUnit;

/**
 * 平台适配器基类：统一同步/流式模型实例的缓存与默认模型兜底，平台差异留给子类。
 *
 * <p>同步与流式模型各用一个 Caffeine 缓存（上限 50 条、写入后 30 分钟过期），
 * 以模型名为键；按动态 {@link PlatformConfig} 创建的实例不进缓存。
 */
@Slf4j
public abstract class AbstractModelAdapter implements ModelAdapter {

    // 缓存名带子类名：每个平台适配器各一份缓存，注册表里互不覆盖。
    private final Cache<String, ChatModel> chatModelCache =
            CacheFactory.newCache(
                    "model.chat." + getClass().getSimpleName(),
                    builder -> builder.maximumSize(50).expireAfterWrite(30, TimeUnit.MINUTES));

    private final Cache<String, StreamingChatModel> streamingModelCache =
            CacheFactory.newCache(
                    "model.streaming." + getClass().getSimpleName(),
                    builder -> builder.maximumSize(50).expireAfterWrite(30, TimeUnit.MINUTES));

    /**
     * 判断 API Key 是否已配置（非 null 且去空白后非空）。
     *
     * @param apiKey 待判断的 API Key，可为 null
     * @return 已配置时为 true
     */
    protected boolean isApiKeyConfigured(String apiKey) {
        return apiKey != null && !apiKey.trim().isEmpty();
    }

    /**
     * 判断平台 Base URL 是否已配置（非 null 且去空白后非空）。
     *
     * @param baseUrl 待判断的 Base URL，可为 null
     * @return 已配置时为 true
     */
    protected boolean isBaseUrlConfigured(String baseUrl) {
        return baseUrl != null && !baseUrl.trim().isEmpty();
    }

    /**
     * 取同步聊天模型：模型名为空时回退平台默认模型，实例按模型名缓存复用。
     *
     * @param modelName 模型名；为 null 或空白时用 {@link #getDefaultModelName()}
     * @return 同步聊天模型；子类未配置凭据时抛 IllegalStateException
     * @throws IllegalStateException 模型名与默认模型均为空时抛出
     */
    @Override
    public ChatModel getChatModel(String modelName) {
        if (modelName == null || modelName.trim().isEmpty()) {
            modelName = getDefaultModelName();
        }
        if (modelName == null || modelName.trim().isEmpty()) {
            throw new IllegalStateException(getPlatformType() + " 平台未配置默认模型");
        }

        final String fn = modelName;
        return chatModelCache.get(
                fn,
                k -> {
                    log.debug("创建新的同步模型实例：{} - {}", getPlatformType(), fn);
                    return createChatModel(fn);
                });
    }

    /**
     * 按动态平台配置新建同步聊天模型，不走缓存（供租户自带配置时使用）。
     *
     * <p>配置为 null 时按适配器自身配置创建；配置校验不通过则抛异常。
     *
     * @param config 动态平台配置，可为 null
     * @param modelName 要创建的模型名
     * @return 新建的同步聊天模型；子类未配置凭据时抛 IllegalStateException
     * @throws IllegalStateException 配置校验不通过时抛出
     */
    public ChatModel createChatModel(PlatformConfig config, String modelName) {
        if (config == null) {
            log.warn("平台配置为 null，使用默认配置创建模型");
            return createChatModel(modelName);
        }

        if (!validateConfig(config)) {
            throw new IllegalStateException(getPlatformType() + " 平台配置验证失败");
        }

        log.debug("使用动态配置创建同步模型：{} - {}", getPlatformType(), modelName);
        return createChatModelWithConfig(config, modelName);
    }

    /**
     * 取流式聊天模型：模型名为空或为 {@code default} 时回退平台默认模型，实例按模型名缓存复用。
     *
     * @param modelName 模型名；为 null、空白或 {@code default} 时用 {@link #getDefaultModelName()}
     * @return 流式聊天模型；子类未配置凭据时抛 IllegalStateException
     * @throws IllegalStateException 模型名与默认模型均为空时抛出
     */
    @Override
    public StreamingChatModel getStreamingChatModel(String modelName) {
        if (modelName == null || modelName.trim().isEmpty() || "default".equals(modelName)) {
            modelName = getDefaultModelName();
        }
        if (modelName == null || modelName.trim().isEmpty()) {
            throw new IllegalStateException(getPlatformType() + " 平台未配置默认模型");
        }

        final String fn = modelName;
        return streamingModelCache.get(
                fn,
                k -> {
                    log.debug("创建新的流式模型实例：{} - {}", getPlatformType(), fn);
                    return createStreamingChatModel(fn);
                });
    }

    /**
     * 按动态平台配置新建流式聊天模型，不走缓存（供租户自带配置时使用）。
     *
     * <p>配置为 null 时按适配器自身配置创建；配置校验不通过则抛异常。
     *
     * @param config 动态平台配置，可为 null
     * @param modelName 要创建的模型名
     * @return 新建的流式聊天模型；子类未配置凭据时抛 IllegalStateException
     * @throws IllegalStateException 配置校验不通过时抛出
     */
    public StreamingChatModel createStreamingChatModel(PlatformConfig config, String modelName) {
        if (config == null) {
            log.warn("平台配置为 null，使用默认配置创建模型");
            return createStreamingChatModel(modelName);
        }

        if (!validateConfig(config)) {
            throw new IllegalStateException(getPlatformType() + " 平台配置验证失败");
        }

        log.debug("使用动态配置创建流式模型：{} - {}", getPlatformType(), modelName);
        return createStreamingChatModelWithConfig(config, modelName);
    }

    /**
     * 子类按自身配置（Base URL、凭据、默认参数）构建同步聊天模型。
     *
     * @param modelName 已解析的非空模型名
     * @return 同步聊天模型；凭据或地址未配置时抛 IllegalStateException
     */
    protected abstract ChatModel createChatModel(String modelName);

    /**
     * 子类按自身配置构建流式聊天模型，流式 HTTP 客户端须支持取消。
     *
     * @param modelName 已解析的非空模型名
     * @return 流式聊天模型；凭据或地址未配置时抛 IllegalStateException
     */
    protected abstract StreamingChatModel createStreamingChatModel(String modelName);

    /**
     * 子类按传入的动态配置构建同步聊天模型（温度、maxTokens、重试次数取自配置）。
     *
     * @param config 已通过 {@link #validateConfig(PlatformConfig)} 校验的平台配置
     * @param modelName 要创建的模型名
     * @return 同步聊天模型；配置缺少凭据或地址时抛 IllegalStateException
     */
    protected abstract ChatModel createChatModelWithConfig(PlatformConfig config, String modelName);

    /**
     * 子类按传入的动态配置构建流式聊天模型，流式 HTTP 客户端须支持取消。
     *
     * @param config 已通过 {@link #validateConfig(PlatformConfig)} 校验的平台配置
     * @param modelName 要创建的模型名
     * @return 流式聊天模型；配置缺少凭据或地址时抛 IllegalStateException
     */
    protected abstract StreamingChatModel createStreamingChatModelWithConfig(
            PlatformConfig config, String modelName);

    /**
     * 校验动态配置是否属于本平台：配置的 platformType 须与适配器平台类型一致。
     * Ollama 等按 adapterType 判定的平台会重写此方法。
     *
     * @param config 待校验的平台配置，非 null
     * @return 平台类型匹配时为 true
     */
    protected boolean validateConfig(PlatformConfig config) {
        if (!getPlatformType().equals(config.getPlatformType())) {
            log.error("平台类型不匹配：期望={},实际={}", getPlatformType(), config.getPlatformType());
            return false;
        }
        return true;
    }

    /**
     * 清空同步与流式模型实例缓存，下次取模型时按最新配置重建。
     */
    public void clearCache() {
        log.info("清空模型缓存：{}", getPlatformType());
        chatModelCache.invalidateAll();
        streamingModelCache.invalidateAll();
    }
}
