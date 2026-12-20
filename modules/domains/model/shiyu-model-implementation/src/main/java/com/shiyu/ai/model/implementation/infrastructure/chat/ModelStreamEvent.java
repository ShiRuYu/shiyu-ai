package com.shiyu.ai.model.implementation.infrastructure.chat;

import com.shiyu.ai.model.contract.model.ChatResponse;

import java.util.List;

/**
 * 模型流式输出的统一事件：各平台的 SSE 分片归一化为此结构后向上游推送。
 * 文本类字段构造时归一化为空串、toolCalls 为空列表；用量字段只在
 * USAGE/COMPLETED 事件有值，其余为 null。
 *
 * @param type 事件类型，必填
 * @param blockIndex 内容块序号，区分同一回复的多个块
 * @param text 文本增量，非文本事件为空串
 * @param reasoning 推理内容增量（思考模型），无则为空串
 * @param toolCallId 工具调用标识，工具事件才有值
 * @param toolName 工具名称，工具事件才有值
 * @param toolArguments 工具参数增量 JSON 片段，非工具事件为空串
 * @param promptTokens 输入 token 数，平台上报用量后才有值
 * @param completionTokens 输出 token 数
 * @param totalTokens 总 token 数
 * @param cacheReadTokens 缓存命中读取的 token 数，平台支持才有值
 * @param cacheWriteTokens 写入缓存的 token 数，平台支持才有值
 * @param reasoningTokens 推理 token 数，思考模型才有值
 * @param finishReason 结束原因，如 stop、tool_calls，终结事件才有值
 * @param providerRequestId 平台侧请求标识，供对账与排障
 * @param toolCalls 本事件携带的完整工具调用列表
 */
public record ModelStreamEvent(
        Type type,
        int blockIndex,
        String text,
        String reasoning,
        String toolCallId,
        String toolName,
        String toolArguments,
        Integer promptTokens,
        Integer completionTokens,
        Integer totalTokens,
        Integer cacheReadTokens,
        Integer cacheWriteTokens,
        Integer reasoningTokens,
        String finishReason,
        String providerRequestId,
        List<ChatResponse.ToolCall> toolCalls) {
    /**
     * 流事件类型：块的开始/增量/完成、用量上报与三种终结状态
     * （COMPLETED 正常结束、FAILED 出错、CANCELLED 被取消）。
     */
    public enum Type {
        BLOCK_STARTED,
        TEXT_DELTA,
        REASONING_DELTA,
        TOOL_CALL_DELTA,
        BLOCK_COMPLETED,
        USAGE,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public ModelStreamEvent {
        if (type == null) throw new IllegalArgumentException("stream event type is required");
        text = text == null ? "" : text;
        reasoning = reasoning == null ? "" : reasoning;
        toolArguments = toolArguments == null ? "" : toolArguments;
        toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    }

    public static ModelStreamEvent text(int blockIndex, String text, String providerRequestId) {
        return new ModelStreamEvent(
                Type.TEXT_DELTA,
                blockIndex,
                text,
                "",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                providerRequestId,
                List.of());
    }
}
