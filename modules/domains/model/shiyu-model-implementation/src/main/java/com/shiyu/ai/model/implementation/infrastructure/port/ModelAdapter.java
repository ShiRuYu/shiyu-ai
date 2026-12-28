package com.shiyu.ai.model.implementation.infrastructure.port;

import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;
import com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformProbeResult;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

import reactor.core.publisher.Flux;

import java.time.Duration;

/**
 * 单个模型平台的适配器端口：按平台代码标识，提供同步/流式 LangChain4j 模型实例，
 * 或以平台原生协议直接执行聊天请求（见 {@link #supportsNativeChat()}）。
 *
 * <p>实现由 ModelManager 按租户平台配置注册与查找；凭据或地址未配置时
 * 建模型方法抛 IllegalStateException（带平台与模型名），{@link #isAvailable()} 返回 false。
 */
public interface ModelAdapter {

    /**
     * 返回本适配器服务的平台代码（如 OPENAI、DEEPSEEK、OLLAMA），用作注册表键。
     *
     * @return 平台代码
     */
    String getPlatformType();

    /**
     * 取同步聊天模型，模型名为空时用平台默认模型；实现可缓存实例。
     *
     * @param modelName 模型名，可为空（用默认模型）
     * @return 同步聊天模型；未配置凭据或地址时抛 IllegalStateException
     */
    ChatModel getChatModel(String modelName);

    /**
     * 取流式聊天模型，模型名为空时用平台默认模型；实现可缓存实例。
     *
     * @param modelName 模型名，可为空（用默认模型）
     * @return 流式聊天模型；未配置凭据或地址时抛 IllegalStateException
     */
    StreamingChatModel getStreamingChatModel(String modelName);

    /**
     * 返回平台默认模型名（来自平台配置或数据库默认模型行）。
     *
     * @return 默认模型名，未配置时为 null
     */
    String getDefaultModelName();

    /**
     * 判断平台当前是否具备调用条件：通用平台看 API Key，Ollama 看 Base URL。
     *
     * @return 可调用时为 true
     */
    boolean isAvailable();

    /**
     * 对话前连通性探活：轻量请求平台端点确认可达与凭据可用，不触发模型生成。
     *
     * <p>默认实现只看 {@link #isAvailable()} 配置口径；真实平台适配器应重写为
     * HTTP 探活（OpenAI 兼容探 /models、Ollama 探 /api/tags）。
     *
     * @param timeout 单次探活超时
     * @return 探活结果，失败时 reason 可直接展示给前端
     */
    default PlatformProbeResult probeConnectivity(Duration timeout) {
        return isAvailable()
                ? PlatformProbeResult.ok()
                : PlatformProbeResult.failed(
                        "平台未配置凭据或地址",
                        com.shiyu.ai.model.contract.model.ChatErrorCode.CONFIG_MISSING);
    }

    /**
     * 探活缓存指纹：连接配置（地址、凭据）变化时指纹须变化，使预检缓存失效。
     * 指纹不得包含凭据明文。
     *
     * @return 连接配置指纹
     */
    default String probeFingerprint() {
        return getPlatformType();
    }

    /**
     * 清空已缓存的模型实例，使下次取模型时按最新配置重建；无缓存实现可空操作。
     */
    void clearCache();

    /**
     * 按动态平台配置新建同步聊天模型，不复用缓存实例。
     *
     * @param config 平台连接与生成参数配置；为 null 时按适配器自身配置创建
     * @param modelName 要创建的模型名
     * @return 新建的同步聊天模型；配置缺少凭据或地址时抛 IllegalStateException
     */
    ChatModel createChatModel(PlatformConfig config, String modelName);

    /**
     * 按动态平台配置新建流式聊天模型，不复用缓存实例。
     *
     * @param config 平台连接与生成参数配置；为 null 时按适配器自身配置创建
     * @param modelName 要创建的模型名
     * @return 新建的流式聊天模型；配置缺少凭据或地址时抛 IllegalStateException
     */
    StreamingChatModel createStreamingChatModel(PlatformConfig config, String modelName);

    /**
     * 判断该平台是否绕过 LangChain4j 模型对象、直接以原生协议执行聊天请求。
     *
     * <p>原生执行保留平台专属字段（例如 DeepSeek 的 reasoning_content、providerRequestId
     * 与用量估算标记），这些字段无法经 LangChain4j 模型对象无损传递。返回 {@code true}
     * 的适配器必须同时实现 {@link #chat(ChatRequest)} 与 {@link #stream(ChatRequest)}，
     * 调用方据此分发，不再按平台代码特判。默认 {@code false}，Generic 与 Ollama
     * 适配器继续走 LangChain4j 模型对象路径，行为不变。
     *
     * @return true 表示该适配器提供原生同步与流式执行
     */
    default boolean supportsNativeChat() {
        return false;
    }

    /**
     * 以平台原生协议同步执行一次聊天请求。
     *
     * @param request 聊天请求，平台与模型已由调用方解析
     * @return 平台原生响应，含用量与平台专属字段
     * @throws UnsupportedOperationException 该平台不提供原生执行时抛出
     */
    default ChatResponse chat(ChatRequest request) {
        throw new UnsupportedOperationException(
                getPlatformType() + " 平台不提供原生聊天执行，请使用 LangChain4j 模型对象");
    }

    /**
     * 以平台原生协议流式执行一次聊天请求，事件格式与平台现行输出一致。
     *
     * @param request 聊天请求，平台与模型已由调用方解析
     * @return 平台原生流式事件序列
     * @throws UnsupportedOperationException 该平台不提供原生执行时抛出
     */
    default Flux<ChatResponse> stream(ChatRequest request) {
        throw new UnsupportedOperationException(
                getPlatformType() + " 平台不提供原生聊天执行，请使用 LangChain4j 模型对象");
    }
}
