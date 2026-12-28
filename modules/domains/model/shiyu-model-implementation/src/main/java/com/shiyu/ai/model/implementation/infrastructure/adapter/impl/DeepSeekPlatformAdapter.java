package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

import reactor.core.publisher.Flux;

import java.time.Duration;

/**
 * DeepSeek 平台适配器：以原生 HTTP 协议执行聊天请求，不经 LangChain4j 模型对象。
 *
 * <p>DeepSeek 的 reasoning_content、providerRequestId、finishReason 与用量估算标记
 * 无法经 LangChain4j 模型对象无损传递，因此本适配器通过 {@link ModelAdapter} 的原生
 * 执行方法（{@link #chat(ChatRequest)} / {@link #stream(ChatRequest)}）直接委托
 * {@link DeepSeekHttpProvider}，同步、流式、用量与错误语义与入体系前逐项一致：
 * 无重试、流事件顺序与字段不变、未配置密钥时抛与此前相同的异常。
 *
 * <p>LangChain4j 模型工厂方法（{@link #getChatModel(String)} 等）明确抛
 * {@link UnsupportedOperationException}：此前注册的 Generic 侧 DeepSeek 适配器
 * 经 ChatEngine 从不可达，直接经 ModelManager 取模型对象的生产调用方不存在，
 * 用显式异常替代静默的第二条执行路径。
 */
public class DeepSeekPlatformAdapter implements ModelAdapter {

    /** 注册时使用的平台代码原样保留，大小写与数据库或硬编码注册一致。 */
    private final String platformType;

    /**
     * 配置侧默认模型名原样保留，可为 null。
     *
     * <p>模型目录与按模型名解析平台此前读的是 Generic 侧注册条目的默认模型名
     * （数据库默认模型或硬编码配置值），与执行侧 Provider 的兜底默认模型是两个值；
     * 这里继续分开保存，保证 {@code availableModels} 与 {@code resolvePlatform}
     * 的可观测行为不变。
     */
    private final String defaultModelName;

    /** 原生 HTTP 执行器，持有 baseUrl、密钥与执行侧兜底默认模型。 */
    private final DeepSeekHttpProvider provider;

    /**
     * 创建 DeepSeek 平台适配器。
     *
     * @param platformType 注册平台代码，原样保留大小写
     * @param baseUrl DeepSeek API 基础地址
     * @param apiKey DeepSeek API 密钥，空白表示未配置
     * @param defaultModelName 配置侧默认模型名，可为 null，仅供模型目录与平台解析读取
     * @param providerDefaultModel 请求未指定模型时执行侧使用的兜底模型名
     */
    public DeepSeekPlatformAdapter(
            String platformType,
            String baseUrl,
            String apiKey,
            String defaultModelName,
            String providerDefaultModel) {
        this.platformType = platformType;
        this.defaultModelName = defaultModelName;
        this.provider = new DeepSeekHttpProvider(baseUrl, apiKey, providerDefaultModel);
    }

    /**
     * 返回注册时使用的平台代码。
     *
     * @return 平台代码，大小写与注册时一致
     */
    @Override
    public String getPlatformType() {
        return platformType;
    }

    /**
     * 返回配置侧默认模型名，未配置时为 null。
     *
     * @return 配置侧默认模型名，可为 null
     */
    @Override
    public String getDefaultModelName() {
        return defaultModelName;
    }

    /**
     * 判断 DeepSeek 密钥是否已配置。
     *
     * @return 密钥非空白时为 true
     */
    @Override
    public boolean isAvailable() {
        return provider.isAvailable();
    }

    /**
     * 对话前探活：委托原生执行器 GET /models 验连通与凭据。
     *
     * @param timeout 单次探活超时
     * @return 探活结果
     */
    @Override
    public com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformProbeResult
            probeConnectivity(Duration timeout) {
        return provider.probeConnectivity(timeout);
    }

    /**
     * 探活缓存指纹：委托原生执行器的连接指纹。
     *
     * @return 连接配置指纹
     */
    @Override
    public String probeFingerprint() {
        return provider.probeFingerprint();
    }

    /**
     * DeepSeek 适配器不缓存模型对象，无缓存可清。
     */
    @Override
    public void clearCache() {
        // 原生 HTTP 执行不持有模型对象缓存。
    }

    /**
     * DeepSeek 以原生 HTTP 协议执行，不经 LangChain4j 模型对象。
     *
     * @return 恒为 true
     */
    @Override
    public boolean supportsNativeChat() {
        return true;
    }

    /**
     * 同步执行一次 DeepSeek 聊天请求，无重试。
     *
     * @param request 聊天请求，平台与模型已由调用方解析
     * @return DeepSeek 原生响应，含推理内容、用量与完成原因
     * @throws IllegalStateException 未配置 DeepSeek 密钥时抛出，消息与入体系前一致
     */
    @Override
    public ChatResponse chat(ChatRequest request) {
        requireAvailable();
        return provider.chat(request);
    }

    /**
     * 流式执行一次 DeepSeek 聊天请求，无重试，事件格式与入体系前一致。
     *
     * @param request 聊天请求，平台与模型已由调用方解析
     * @return DeepSeek 原生流式事件序列
     * @throws IllegalStateException 未配置 DeepSeek 密钥时在返回流之前抛出，消息与入体系前一致
     */
    @Override
    public Flux<ChatResponse> stream(ChatRequest request) {
        requireAvailable();
        return provider.stream(request);
    }

    /**
     * DeepSeek 不提供 LangChain4j 同步模型对象。
     *
     * @param modelName 模型名
     * @return 不返回，恒抛异常
     * @throws UnsupportedOperationException 恒抛出，执行请走 {@link #chat(ChatRequest)}
     */
    @Override
    public ChatModel getChatModel(String modelName) {
        throw unsupportedModelFactory();
    }

    /**
     * DeepSeek 不提供 LangChain4j 流式模型对象。
     *
     * @param modelName 模型名
     * @return 不返回，恒抛异常
     * @throws UnsupportedOperationException 恒抛出，执行请走 {@link #stream(ChatRequest)}
     */
    @Override
    public StreamingChatModel getStreamingChatModel(String modelName) {
        throw unsupportedModelFactory();
    }

    /**
     * DeepSeek 不按动态配置创建 LangChain4j 同步模型对象。
     *
     * @param config 平台动态配置
     * @param modelName 模型名
     * @return 不返回，恒抛异常
     * @throws UnsupportedOperationException 恒抛出，执行请走 {@link #chat(ChatRequest)}
     */
    @Override
    public ChatModel createChatModel(PlatformConfig config, String modelName) {
        throw unsupportedModelFactory();
    }

    /**
     * DeepSeek 不按动态配置创建 LangChain4j 流式模型对象。
     *
     * @param config 平台动态配置
     * @param modelName 模型名
     * @return 不返回，恒抛异常
     * @throws UnsupportedOperationException 恒抛出，执行请走 {@link #stream(ChatRequest)}
     */
    @Override
    public StreamingChatModel createStreamingChatModel(PlatformConfig config, String modelName) {
        throw unsupportedModelFactory();
    }

    private void requireAvailable() {
        if (!provider.isAvailable()) {
            throw new IllegalStateException("DeepSeek structured provider is not configured");
        }
    }

    private UnsupportedOperationException unsupportedModelFactory() {
        return new UnsupportedOperationException(
                "DEEPSEEK 平台使用原生 HTTP 执行，不提供 LangChain4j 模型对象");
    }
}
