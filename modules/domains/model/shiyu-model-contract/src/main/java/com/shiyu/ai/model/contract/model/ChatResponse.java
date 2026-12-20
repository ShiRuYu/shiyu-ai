package com.shiyu.ai.model.contract.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 对话生成的结果或流式增量块：成功时带内容/工具调用与 token 用量，失败时 success 为 false 并在 errorMessage 说明原因。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatResponse {
    /**
     * 本次生成或增量块是否成功。
     */
    private boolean success;
    /**
     * 回复文本；流式场景为本块增量。
     */
    private String content;
    /**
     * 模型推理过程文本，供应商不返回时为 null。
     */
    private String reasoningContent;
    /**
     * 实际应答的平台编码。
     */
    private String platform;
    /**
     * 实际应答的模型名称。
     */
    private String model;
    /**
     * 失败原因，成功时为 null。
     */
    private String errorMessage;
    /**
     * 失败的稳定错误分类码（见 {@link ChatErrorCode}），成功时为 null；落库 errorCode 只存此码。
     */
    private String errorCode;
    /**
     * 流式事件类型，同步回复可为 null。
     */
    private String eventType;
    /**
     * 输入 token 数，供应商未返回时为 null。
     */
    private Integer promptTokens;
    /**
     * 输出 token 数，供应商未返回时为 null。
     */
    private Integer completionTokens;
    /**
     * 输入与输出 token 合计。
     */
    private Integer totalTokens;
    /**
     * 用量是否为本地估算值而非供应商回传。
     */
    private boolean estimatedUsage;
    /**
     * 工具调用 ID，非工具调用块为 null。
     */
    private String toolCallId;
    /**
     * 被调用的工具名称。
     */
    private String toolName;
    /**
     * 工具调用参数 JSON 字符串。
     */
    private String toolArguments;
    /**
     * 流式内容块序号，用于前端按序拼接。
     */
    private Integer blockIndex;
    /**
     * 生成结束原因，如正常结束或达到长度上限。
     */
    private String finishReason;
    /**
     * 供应商侧请求 ID，用于排查问题时对账。
     */
    private String providerRequestId;
    /**
     * 命中提示缓存读取的 token 数。
     */
    private Integer cacheReadTokens;
    /**
     * 写入提示缓存的 token 数。
     */
    private Integer cacheWriteTokens;
    /**
     * 推理消耗的 token 数。
     */
    private Integer reasoningTokens;
    /**
     * 本轮全部工具调用，同步回复时汇总给出。
     */
    private List<ToolCall> toolCalls;

    /**
     * 单个工具调用：调用 ID、工具名与参数 JSON。
     */
    public record ToolCall(String id, String name, String arguments) {}
}
