package com.shiyu.ai.model.contract.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 一次对话生成的统一请求：指定平台/模型（或路由）、消息与采样参数，并携带租户、用户与生成运行标识供计量和追踪。messages/tools 默认为空列表，setter 对 null 做空列表兜底并复制入参。
 */
@Data
@Builder
@AllArgsConstructor
public class ChatRequest {
    /**
     * 目标平台编码；走路由时可为空，由 modelRouteId 决定。
     */
    private String platform;
    /**
     * 目标模型名称；走路由时可为空。
     */
    private String model;
    /**
     * 模型路由策略 ID，非空时按策略的有序候选模型选型。
     */
    private String modelRouteId;
    /**
     * 发起调用的租户 ID，用于配置解析与用量归属。
     */
    private long tenantId;
    /**
     * 发起调用的用户 ID，用于用量归属。
     */
    private long userId;
    /**
     * 生成运行 ID，用于把本次调用与上层生成任务关联。
     */
    private String generationRunId;
    /**
     * 对话消息列表，按时间顺序排列。
     */
    private List<ChatMessage> messages;
    /**
     * 对话类型，区分普通聊天与其它生成场景。
     */
    private ChatType chatType;
    /**
     * 采样温度，null 表示用平台/模型默认值。
     */
    private Double temperature;
    /**
     * 最大输出 token 数，null 表示用平台/模型默认值。
     */
    private Integer maxOutputTokens;
    /**
     * 推理强度档位，null 表示不指定。
     */
    private String reasoningEffort;
    /**
     * 可供模型调用的工具定义列表。
     */
    private List<ToolDefinition> tools;

    /**
     * 创建空请求，messages 与 tools 初始化为空列表。
     */
    public ChatRequest() {
        this.messages = List.of();
        this.tools = List.of();
    }

    /**
     * 设置消息列表，null 转为空列表并复制入参以防外部修改。
     *
     * @param messages 对话消息列表，可为 null
     */
    public void setMessages(List<ChatMessage> messages) {
        this.messages = messages == null ? List.of() : List.copyOf(messages);
    }

    /**
     * 设置工具定义列表，null 转为空列表并复制入参以防外部修改。
     *
     * @param tools 工具定义列表，可为 null
     */
    public void setTools(List<ToolDefinition> tools) {
        this.tools = tools == null ? List.of() : List.copyOf(tools);
    }

    /**
     * 模型可调用的工具定义：名称、用途说明与参数 JSON Schema。
     */
    public record ToolDefinition(String name, String description, String parametersJson) {}
}
