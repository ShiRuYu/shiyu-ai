package com.shiyu.ai.model.implementation.infrastructure.port;

import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.implementation.infrastructure.adapter.config.PlatformConfig;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;

import reactor.core.publisher.Flux;

/**
 * 将 模型 在不同层之间进行适配、转换或组装。
 */
public interface ModelAdapter {

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回 模型 相关操作生成的结果数据。
     */
    String getPlatformType();

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    ChatModel getChatModel(String modelName);

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    StreamingChatModel getStreamingChatModel(String modelName);

    /**
     * 查询 模型 相关业务数据，并返回处理结果。
     *
     * @return 返回 模型 相关操作生成的结果数据。
     */
    String getDefaultModelName();

    /**
     * 判断当前条件是否满足。
     *
     * @return 条件是否满足。
     */
    boolean isAvailable();

    /**
     * 删除指定业务对象或关联数据。
     */
    void clearCache();

    /**
     * 创建或保存 模型 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
     */
    ChatModel createChatModel(PlatformConfig config, String modelName);

    /**
     * 创建或保存 模型 相关业务数据，并返回处理结果。
     *
     * @param config 用于完成本次业务处理的 config 参数。
     * @param modelName 用于完成本次业务处理的 modelName 参数。
     * @return 返回 模型 相关操作生成的结果数据。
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
