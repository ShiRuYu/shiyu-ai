package com.shiyu.ai.conversation.implementation.web.adapter;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;
import com.shiyu.ai.model.contract.api.ModelRoutingPort;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 在 OpenAI 兼容协议的原始请求、响应和流事件与内部聊天模型之间做双向翻译。
 *
 * <p>本组件只处理协议字段、消息内容、工具定义、用量和事件载荷；模型调用、运行时记录与会话持久化仍由控制器编排。
 */
@Component
public class OpenAiProtocolAdapter {
    /** 对外暴露的统一模型失败信息，避免泄漏供应商错误细节。 */
    public static final String PUBLIC_MODEL_FAILURE = "model call failed";

    /** 解析可用模型、模型所属平台和默认平台的路由端口。 */
    private final ModelRoutingPort modelManager;

    /**
     * 注入模型路由端口，用于模型列表和平台解析。
     */
    public OpenAiProtocolAdapter(ModelRoutingPort modelManager) {
        this.modelManager = modelManager;
    }

    /**
     * 把可用模型描述翻译为 OpenAI 模型列表响应。
     */
    public Map<String, Object> models() {
        List<Map<String, Object>> data =
                modelManager.availableModels().stream()
                        .map(
                                model ->
                                        Map.<String, Object>of(
                                                "id",
                                                model.id(),
                                                "object",
                                                "model",
                                                "owned_by",
                                                model.platform()))
                        .toList();
        return Map.of("object", "list", "data", data);
    }

    /**
     * 把 Chat Completions 请求中的原始消息翻译为内部消息，并拒绝空消息列表。
     */
    public List<ChatMessage> messages(ChatCompletionRequest request) {
        return requireMessages(structured(request.messages()));
    }

    /**
     * 把 Responses 请求的字符串或消息数组输入翻译为内部消息，并拒绝空输入。
     */
    public List<ChatMessage> messages(ResponsesRequest request) {
        List<Map<String, Object>> raw = messageMaps(request.input());
        List<ChatMessage> messages =
                raw.isEmpty() && request.input() instanceof String s
                        ? List.of(ChatMessage.text("user", s))
                        : structured(raw);
        return requireMessages(messages);
    }

    /**
     * 根据 Chat Completions 请求和已翻译消息组装内部模型请求。
     */
    public ChatRequest chatRequest(
            ChatCompletionRequest request,
            List<ChatMessage> messages,
            String provider,
            long tenantId,
            long userId) {
        return ChatRequest.builder()
                .platform(provider)
                .model(request.model())
                .messages(messages)
                .tenantId(tenantId)
                .temperature(request.temperature())
                .maxOutputTokens(safeMaxOutputTokens(request.maxOutputTokens()))
                .userId(userId)
                .reasoningEffort(request.reasoningEffort())
                .tools(tools(request.tools()))
                .build();
    }

    /**
     * 根据 Responses 请求和已翻译消息组装内部模型请求。
     */
    public ChatRequest chatRequest(
            ResponsesRequest request,
            List<ChatMessage> messages,
            String provider,
            long tenantId,
            long userId) {
        return ChatRequest.builder()
                .platform(provider)
                .model(request.model())
                .messages(messages)
                .tenantId(tenantId)
                .temperature(request.temperature())
                .maxOutputTokens(safeMaxOutputTokens(request.maxOutputTokens()))
                .userId(userId)
                .reasoningEffort(request.reasoningEffort())
                .tools(tools(request.tools()))
                .build();
    }

    /**
     * 判断请求是否要求保存会话：显式 store 为真或已给出会话标识时保存。
     */
    public boolean shouldStore(Boolean store, String conversationId) {
        return Boolean.TRUE.equals(store) || hasText(conversationId);
    }

    /**
     * 为指定 SSE 事件名和模型创建一次流式响应翻译会话。
     */
    public StreamTranslator streamTranslator(String event, String model) {
        return new StreamTranslator(event, model);
    }

    /**
     * 返回模型失败时可记录的内部原因；响应没有可用错误信息时使用统一失败信息。
     */
    public String failureMessage(ChatResponse response) {
        return response == null
                        || response.getErrorMessage() == null
                        || response.getErrorMessage().isBlank()
                ? PUBLIC_MODEL_FAILURE
                : response.getErrorMessage();
    }

    /**
     * 把内部聊天响应翻译为 Chat Completions 非流式响应。
     */
    public Map<String, Object> completion(String model, ChatResponse response) {
        String content = Optional.ofNullable(response.getContent()).orElse("");
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("role", "assistant");
        message.put("content", content);
        if (response.getToolCalls() != null && !response.getToolCalls().isEmpty()) {
            message.put(
                    "tool_calls",
                    response.getToolCalls().stream()
                            .map(
                                    call ->
                                            Map.of(
                                                    "id",
                                                    call.id(),
                                                    "type",
                                                    "function",
                                                    "function",
                                                    Map.of(
                                                            "name",
                                                            call.name(),
                                                            "arguments",
                                                            Optional.ofNullable(call.arguments())
                                                                    .orElse("{}"))))
                            .toList());
        }
        return Map.of(
                "id",
                Ids.prefixed("chatcmpl_"),
                "object",
                "chat.completion",
                "created",
                Instant.now().getEpochSecond(),
                "model",
                model,
                "choices",
                List.of(
                        Map.of(
                                "index",
                                0,
                                "message",
                                message,
                                "finish_reason",
                                response.getToolCalls() == null || response.getToolCalls().isEmpty()
                                        ? "stop"
                                        : "tool_calls")),
                "usage",
                usage(response));
    }

    /**
     * 把内部聊天响应翻译为 Responses 非流式响应。
     */
    public Map<String, Object> response(String model, ChatResponse response) {
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("type", "message");
        output.put("role", "assistant");
        output.put(
                "content",
                List.of(
                        Map.of(
                                "type",
                                "output_text",
                                "text",
                                Optional.ofNullable(response.getContent()).orElse(""))));
        if (response.getToolCalls() != null && !response.getToolCalls().isEmpty()) {
            output.put(
                    "tool_calls",
                    response.getToolCalls().stream()
                            .map(
                                    call ->
                                            Map.of(
                                                    "id",
                                                    call.id(),
                                                    "type",
                                                    "function",
                                                    "name",
                                                    call.name(),
                                                    "arguments",
                                                    Optional.ofNullable(call.arguments())
                                                            .orElse("{}")))
                            .toList());
        }
        return Map.of(
                "id",
                Ids.prefixed("resp_"),
                "object",
                "response",
                "created",
                Instant.now().getEpochSecond(),
                "model",
                model,
                "output",
                List.of(output),
                "usage",
                usage(response));
    }

    /**
     * 把内部响应的 token 计数翻译为 OpenAI usage 字段，缺失计数按内容长度估算。
     */
    public Map<String, Integer> usage(ChatResponse response) {
        return usageValues(response);
    }

    /**
     * 按内容长度粗略估算 token 数，结果至少为一。
     */
    public int estimate(String value) {
        return estimateValue(value);
    }

    /**
     * 优先使用请求指定的平台，否则按模型解析平台，模型为空时使用默认平台。
     */
    public String platform(String model, String requestedPlatform) {
        if (hasText(requestedPlatform)) return requestedPlatform.trim().toUpperCase(Locale.ROOT);
        if (hasText(model)) {
            return modelManager.resolvePlatform(model);
        }
        return modelManager.defaultPlatform();
    }

    /**
     * 判断字符串是否包含非空白字符。
     */
    public boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Chat Completions 请求的协议字段，保留既有 JSON 别名。
     */
    public record ChatCompletionRequest(
            String model,
            String platform,
            List<Map<String, Object>> messages,
            Boolean stream,
            Boolean store,
            Double temperature,
            @JsonAlias({"max_tokens", "max_output_tokens"}) Integer maxOutputTokens,
            List<Map<String, Object>> tools,
            @JsonAlias({"conversation_id", "shiyu_conversation_id"}) String conversationId,
            @JsonAlias({"reasoning_effort"}) String reasoningEffort) {}

    /**
     * Responses 请求的协议字段，保留既有 JSON 别名。
     */
    public record ResponsesRequest(
            String model,
            String platform,
            Object input,
            Boolean stream,
            Boolean store,
            Double temperature,
            @JsonAlias({"max_output_tokens", "max_tokens"}) Integer maxOutputTokens,
            List<Map<String, Object>> tools,
            @JsonAlias({"conversation_id", "shiyu_conversation_id"}) String conversationId,
            @JsonAlias({"reasoning_effort"}) String reasoningEffort) {}

    /**
     * 一次 OpenAI 流式响应的翻译状态，维护事件序号、累计文本和终态类型。
     */
    public static final class StreamTranslator {
        /** 每个数据块使用的 SSE 事件名。 */
        private final String event;

        /** 数据块中回显的模型标识。 */
        private final String model;

        /** 本次流式响应在协议载荷中使用的标识。 */
        private final String id = Ids.prefixed("chatcmpl_");

        /** 是否按 Responses 事件格式组装载荷。 */
        private final boolean responses;

        /** 已翻译文本增量累计出的完整回答。 */
        private final StringBuilder answer = new StringBuilder();

        /** SSE 事件序号生成器。 */
        private final AtomicInteger seq = new AtomicInteger();

        /** 最近收到的完成、失败或取消终态类型。 */
        private final AtomicReference<String> terminal = new AtomicReference<>();

        /**
         * 按 SSE 事件名和模型初始化一次流式翻译。
         */
        private StreamTranslator(String event, String model) {
            this.event = event;
            this.model = model;
            this.responses = event.startsWith("response.");
        }

        /**
         * 归一化内部块的事件类型，并记录完成、失败或取消终态。
         */
        public String eventType(ChatResponse chunk) {
            String type = chunk.getEventType() == null ? "DELTA" : chunk.getEventType();
            if ("COMPLETED".equals(type)
                    || "FAILED".equals(type)
                    || "CANCELLED".equals(type)) terminal.set(type);
            return type;
        }

        /**
         * 把一个内部流式块按其事件类型翻译为带序号的 OpenAI SSE 事件。
         */
        public ServerSentEvent<String> translate(ChatResponse chunk, String type) {
            Map<String, Object> payload;
            if ("TOOL_CALL".equals(type)) {
                payload =
                        responses
                                ? Map.of(
                                        "type",
                                        "response.function_call_arguments.delta",
                                        "response_id",
                                        id,
                                        "delta",
                                        Optional.ofNullable(
                                                        chunk.getToolArguments())
                                                .orElse("{}"))
                                : Map.of(
                                        "id",
                                        id,
                                        "object",
                                        "chat.completion.chunk",
                                        "model",
                                        model,
                                        "choices",
                                        List.of(
                                                Map.of(
                                                        "index",
                                                        0,
                                                        "delta",
                                                        Map.of(
                                                                "tool_call_id",
                                                                        Optional
                                                                                .ofNullable(
                                                                                        chunk
                                                                                                .getToolCallId())
                                                                                .orElse(
                                                                                        ""),
                                                                "name",
                                                                        Optional
                                                                                .ofNullable(
                                                                                        chunk
                                                                                                .getToolName())
                                                                                .orElse(
                                                                                        "tool"),
                                                                "arguments",
                                                                        Optional
                                                                                .ofNullable(
                                                                                        chunk
                                                                                                .getToolArguments())
                                                                                .orElse(
                                                                                        "{}")))));
            } else if ("REASONING_DELTA".equals(type)) {
                String reasoning =
                        Optional.ofNullable(chunk.getReasoningContent()).orElse("");
                payload =
                        responses
                                ? Map.of(
                                        "type",
                                        "response.reasoning_text.delta",
                                        "response_id",
                                        id,
                                        "delta",
                                        reasoning)
                                : Map.of(
                                        "id",
                                        id,
                                        "object",
                                        "chat.completion.chunk",
                                        "model",
                                        model,
                                        "choices",
                                        List.of(
                                                Map.of(
                                                        "index",
                                                        0,
                                                        "delta",
                                                        Map.of(
                                                                "reasoning_content",
                                                                reasoning))));
            } else if ("USAGE".equals(type)) {
                payload =
                        responses
                                ? Map.of(
                                        "type",
                                        "response.usage",
                                        "response_id",
                                        id,
                                        "usage",
                                        usageValues(chunk))
                                : Map.of(
                                        "id",
                                        id,
                                        "object",
                                        "chat.completion.chunk",
                                        "model",
                                        model,
                                        "choices",
                                        List.of(),
                                        "usage",
                                        usageValues(chunk));
            } else if ("COMPLETED".equals(type)) {
                payload =
                        responses
                                ? Map.of(
                                        "type",
                                        "response.completed",
                                        "response_id",
                                        id)
                                : Map.of(
                                        "id",
                                        id,
                                        "object",
                                        "chat.completion.chunk",
                                        "model",
                                        model,
                                        "choices",
                                        List.of(
                                                Map.of(
                                                        "index",
                                                        0,
                                                        "delta",
                                                        Map.of(),
                                                        "finish_reason",
                                                        "stop")));
            } else if ("FAILED".equals(type) || "CANCELLED".equals(type)) {
                payload =
                        responses
                                ? Map.of(
                                        "type",
                                        "response." + type.toLowerCase(Locale.ROOT),
                                        "response_id",
                                        id,
                                        "error",
                                        PUBLIC_MODEL_FAILURE)
                                : Map.of(
                                        "id",
                                        id,
                                        "object",
                                        "chat.completion.chunk",
                                        "model",
                                        model,
                                        "choices",
                                        List.of(),
                                        "error",
                                        PUBLIC_MODEL_FAILURE);
            } else {
                String text = Optional.ofNullable(chunk.getContent()).orElse("");
                answer.append(text);
                payload =
                        responses
                                ? Map.of(
                                        "type",
                                        "response.output_text.delta",
                                        "response_id",
                                        id,
                                        "delta",
                                        text)
                                : Map.of(
                                        "id",
                                        id,
                                        "object",
                                        "chat.completion.chunk",
                                        "model",
                                        model,
                                        "choices",
                                        List.of(
                                                Map.of(
                                                        "index",
                                                        0,
                                                        "delta",
                                                        Map.of("content", text))));
            }
            return ServerSentEvent.<String>builder()
                    .id(String.valueOf(seq.getAndIncrement()))
                    .event(event)
                    .data(JSONUtils.toJsonString(payload))
                    .build();
        }

        /**
         * 创建流结束标记事件，并占用下一个 SSE 序号。
         */
        public ServerSentEvent<String> done() {
            return ServerSentEvent.<String>builder()
                    .id(String.valueOf(seq.getAndIncrement()))
                    .data("[DONE]")
                    .build();
        }

        /**
         * 返回已累计的文本增量。
         */
        public String answer() {
            return answer.toString();
        }

        /**
         * 返回已记录的终态类型，未收到终态时为空。
         */
        public String terminalType() {
            return terminal.get();
        }
    }

    /**
     * 把请求的最大输出 token 数限制在一到十二万八千之间，空值保持为空。
     */
    private Integer safeMaxOutputTokens(Integer requested) {
        if (requested == null) return null;
        return Math.max(1, Math.min(requested, 128_000));
    }

    /**
     * 拒绝空的内部消息列表，否则原样返回消息。
     */
    private List<ChatMessage> requireMessages(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "at least one message is required");
        }
        return messages;
    }

    /**
     * 计算 OpenAI usage 的输入、输出和总 token 数，缺失值按内容长度估算。
     */
    private static Map<String, Integer> usageValues(ChatResponse response) {
        int p =
                response.getPromptTokens() == null
                        ? estimateValue(response.getContent())
                        : response.getPromptTokens();
        int c =
                response.getCompletionTokens() == null
                        ? estimateValue(response.getContent())
                        : response.getCompletionTokens();
        return Map.of(
                "prompt_tokens",
                p,
                "completion_tokens",
                c,
                "total_tokens",
                response.getTotalTokens() == null ? p + c : response.getTotalTokens());
    }

    /**
     * 按 TokenEstimator 中文感知口径估算文本 token 数，结果至少为一。
     */
    private static int estimateValue(String value) {
        return Math.max(1, TokenEstimator.estimateTokens(value));
    }

    /**
     * 把原始消息映射逐条翻译为内部消息，包括文本、多模态内容、工具调用和工具结果。
     */
    private List<ChatMessage> structured(List<Map<String, Object>> messages) {
        if (messages == null) return List.of();
        return messages.stream()
                .map(
                        message -> {
                            if (message == null) {
                                throw new org.springframework.web.server.ResponseStatusException(
                                        org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                                        "message must be an object");
                            }
                            String role = String.valueOf(message.getOrDefault("role", "user"));
                            Object raw = message.get("content");
                            List<ChatMessage.ContentPart> content = new ArrayList<>();
                            if (raw instanceof String text)
                                content.add(new ChatMessage.ContentPart("text", text, null, null));
                            else if (raw instanceof Collection<?> parts)
                                for (Object part : parts) content.add(contentPart(part));
                            else if (raw != null)
                                content.add(
                                        new ChatMessage.ContentPart(
                                                "text", String.valueOf(raw), null, null));
                            if ("assistant".equalsIgnoreCase(role)
                                    && message.get("tool_calls") instanceof Collection<?> calls) {
                                for (Object call : calls) {
                                    if (!(call instanceof Map<?, ?> map)) continue;
                                    Object fn = map.get("function");
                                    if (fn instanceof Map<?, ?> function)
                                        content.add(
                                                new ChatMessage.ContentPart(
                                                        "tool_call",
                                                        String.valueOf(
                                                                value(function, "arguments", "{}")),
                                                        null,
                                                        null,
                                                        String.valueOf(
                                                                value(map, "id", "tool-call")),
                                                        String.valueOf(
                                                                value(function, "name", "tool")),
                                                        String.valueOf(
                                                                value(function, "arguments", "{}")),
                                                        null));
                                }
                            }
                            if ("tool".equalsIgnoreCase(role)) {
                                String id =
                                        String.valueOf(
                                                message.getOrDefault("tool_call_id", "tool"));
                                content =
                                        List.of(
                                                new ChatMessage.ContentPart(
                                                        "tool_result",
                                                        textContent(content),
                                                        null,
                                                        null,
                                                        id,
                                                        String.valueOf(
                                                                message.getOrDefault(
                                                                        "name", "tool")),
                                                        null,
                                                        null));
                            }
                            return new ChatMessage(role, content);
                        })
                .toList();
    }

    /**
     * 把单个原始内容部分翻译为内部内容部分，并归一化 Responses 的输入类型名。
     */
    private ChatMessage.ContentPart contentPart(Object value) {
        if (!(value instanceof Map<?, ?> map))
            return new ChatMessage.ContentPart("text", String.valueOf(value), null, null);
        String type = String.valueOf(value(map, "type", "text"));
        Object text = map.containsKey("text") ? map.get("text") : map.get("content");
        Object uri = map.get("image_url");
        if (uri instanceof Map<?, ?> image) uri = image.get("url");
        if ("input_text".equals(type)) type = "text";
        if ("input_image".equals(type)) type = "image";
        if ("input_audio".equals(type)) type = "audio";
        return new ChatMessage.ContentPart(
                type,
                text == null ? null : String.valueOf(text),
                uri == null ? null : String.valueOf(uri),
                map.get("mime_type") == null ? null : String.valueOf(map.get("mime_type")));
    }

    /**
     * 拼接内容部分中的全部非空文本。
     */
    private String textContent(List<ChatMessage.ContentPart> parts) {
        return parts.stream()
                .map(ChatMessage.ContentPart::text)
                .filter(Objects::nonNull)
                .reduce("", String::concat);
    }

    /**
     * 把原始工具定义翻译为内部工具定义，并拒绝缺少函数名的工具。
     */
    private List<ChatRequest.ToolDefinition> tools(List<Map<String, Object>> raw) {
        if (raw == null) return List.of();
        List<ChatRequest.ToolDefinition> result = new ArrayList<>();
        for (Map<String, Object> item : raw) {
            if (item == null) continue;
            Object function = item.get("function");
            Map<?, ?> fn = function instanceof Map<?, ?> map ? map : item;
            String name = String.valueOf(value(fn, "name", ""));
            if (name.isBlank())
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                        "tool function name is required");
            Object schema = fn.get("parameters");
            result.add(
                    new ChatRequest.ToolDefinition(
                            name,
                            String.valueOf(value(fn, "description", "")),
                            schema == null ? "{}" : JSONUtils.toJsonString(schema)));
        }
        return List.copyOf(result);
    }

    /**
     * 读取原始映射中的值，缺失或为空时返回给定回退值。
     */
    private Object value(Map<?, ?> map, String key, Object fallback) {
        Object value = map.get(key);
        return value == null ? fallback : value;
    }

    /**
     * 从 Responses 输入中保留映射类型的消息项，非集合输入按空列表处理。
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> messageMaps(Object input) {
        if (!(input instanceof Collection<?> collection)) return List.of();
        return collection.stream()
                .filter(Map.class::isInstance)
                .map(value -> (Map<String, Object>) value)
                .toList();
    }
}
