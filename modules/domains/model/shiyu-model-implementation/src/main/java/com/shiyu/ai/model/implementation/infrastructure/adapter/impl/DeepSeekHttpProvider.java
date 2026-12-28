package com.shiyu.ai.model.implementation.infrastructure.adapter.impl;

import com.shiyu.ai.common.foundation.exception.BaseBizException;
import com.shiyu.ai.common.foundation.http.HttpClientFactory;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.model.contract.model.ChatErrorCode;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;

import com.shiyu.ai.model.contract.model.PlatformCode;
import reactor.core.publisher.Flux;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.Serial;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * DeepSeek 原生 HTTP 执行器：绕过 LangChain4j，直接调用 chat/completions 接口，
 * 保留 reasoning_content、providerRequestId 与用量估算标记等平台专属字段。
 *
 * <p>同步与流式（SSE）共用同一请求组装：消息内容部件（text/reasoning/image/
 * tool_call/tool_result）在此翻译为 DeepSeek 协议，audio/file 部件直接拒绝。
 * 接口未返回 usage 时本地估算 token 并标记 estimatedUsage。
 */
@SuppressWarnings("unchecked")
public final class DeepSeekHttpProvider {
    /**
     * JDK HttpClient，连接超时 10 秒。
     */
    private final HttpClient client;
    /**
     * 完整的 chat/completions 端点地址，由 Base URL 规范化得到。
     */
    private final String endpoint;
    /** 规范化后的 Base URL，供对话前探活使用。 */
    private final String baseUrl;
    /**
     * DeepSeek API Key；为空时不可用。
     */
    private final String apiKey;
    /**
     * 请求未指定模型时的默认模型，默认 deepseek-flash。
     */
    private final String defaultModel;
    /**
     * 单次请求超时，默认 60 秒。
     */
    private final Duration requestTimeout;

    /**
     * 以默认超时（请求 60 秒、连接 10 秒）创建执行器；Base URL 为 null 时用官方地址，
     * 已带 /v1 后缀时只补 /chat/completions，否则补 /v1/chat/completions。
     *
     * @param baseUrl DeepSeek API Base URL，可为 null
     * @param apiKey DeepSeek API Key，可为 null（视为未配置）
     * @param defaultModel 默认模型名，空白时用 deepseek-flash
     */
    public DeepSeekHttpProvider(String baseUrl, String apiKey, String defaultModel) {
        this(
                baseUrl,
                apiKey,
                defaultModel,
                Duration.ofSeconds(60),
                HttpClientFactory.newClient());
    }

    DeepSeekHttpProvider(
            String baseUrl,
            String apiKey,
            String defaultModel,
            Duration requestTimeout,
            HttpClient client) {
        String base = Objects.toString(baseUrl, "https://api.deepseek.com").replaceAll("/+$", "");
        this.baseUrl = base;
        this.endpoint =
                base.endsWith("/v1") ? base + "/chat/completions" : base + "/v1/chat/completions";
        this.apiKey = Objects.toString(apiKey, "");
        this.defaultModel = defaultModel == null || defaultModel.isBlank()
                ? "deepseek-flash" : defaultModel;
        this.requestTimeout = requestTimeout == null ? Duration.ofSeconds(60) : requestTimeout;
        this.client = client;
    }

    /**
     * API Key 非空白即视为可用（不探活端点）。
     *
     * @return API Key 已配置时为 true
     */
    public boolean isAvailable() {
        return !apiKey.isBlank();
    }

    /**
     * 对话前探活：GET /models 验连通与凭据，不触发模型生成。
     *
     * @param timeout 单次探活超时
     * @return 探活结果
     */
    public com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformProbeResult
            probeConnectivity(Duration timeout) {
        return com.shiyu.ai.model.implementation.infrastructure.preflight.HttpPlatformProbe
                .probeOpenAiCompatible(baseUrl, apiKey, timeout);
    }

    /**
     * 探活缓存指纹：地址与凭据哈希，不含凭据明文。
     *
     * @return 连接配置指纹
     */
    public String probeFingerprint() {
        return baseUrl + "|" + apiKey.hashCode();
    }

    /**
     * 同步执行一次聊天：组装原生请求、解析首个 choice 的正文/reasoning/工具调用与 usage。
     *
     * <p>无正文且无工具调用时返回 success=false、eventType=FAILED 的响应（不抛异常）；
     * usage 缺失时本地估算并标记 estimatedUsage；HTTP 非 2xx 或响应畸形抛 DeepSeekProviderException。
     *
     * @param request 聊天请求，模型为空时用默认模型
     * @return 含正文、reasoning、工具调用、用量与 providerRequestId 的响应
     */
    public ChatResponse chat(ChatRequest request) {
        HttpResponse<String> response = send(request, false);
        Map<String, Object> body = parseBody(response);
        Map<String, Object> choice = firstMap(body.get("choices"));
        Map<String, Object> message = map(choice.get("message"));
        String content = string(message.get("content"));
        String reasoning = string(message.get("reasoning_content"));
        List<ChatResponse.ToolCall> calls = parseToolCalls(message.get("tool_calls"));
        Map<String, Object> usage = map(body.get("usage"));
        int input = number(usage.get("prompt_tokens"));
        int output = number(usage.get("completion_tokens"));
        int total = number(usage.get("total_tokens"));
        boolean estimated = usage.isEmpty();
        if (estimated) {
            input = estimateInput(request);
            output = Math.max(1, TokenEstimator.estimateTokens(content));
            total = input + output;
        }
        String finish = string(choice.get("finish_reason"));
        boolean hasAssistantOutput = !content.isBlank() || !calls.isEmpty();
        return ChatResponse.builder()
                .success(hasAssistantOutput)
                .eventType(hasAssistantOutput ? "COMPLETED" : "FAILED")
                .errorMessage(
                        hasAssistantOutput ? null : "DeepSeek returned no visible assistant content")
                .errorCode(
                        hasAssistantOutput
                                ? null
                                : ChatErrorCode.UPSTREAM_PROTOCOL_ERROR.code())
                .content(content)
                .reasoningContent(reasoning)
                .platform(PlatformCode.DEEPSEEK.code())
                .model(string(body.get("model"), resolveModel(request)))
                .toolCalls(calls)
                .promptTokens(input)
                .completionTokens(output)
                .totalTokens(total)
                .estimatedUsage(estimated)
                .providerRequestId(
                        string(
                                body.get("id"),
                                response.headers().firstValue("X-Request-ID").orElse(null)))
                .finishReason(finish)
                .build();
    }

    /**
     * 流式执行一次聊天：订阅后在 boundedElastic 线程读 SSE，逐帧发出
     * BLOCK_STARTED / REASONING_DELTA / DELTA / TOOL_CALL / USAGE 事件，
     * 以 BLOCK_COMPLETED、COMPLETED 收尾；取消订阅会中断读取线程并发 CANCELLED。
     *
     * <p>未收到终止帧（finish_reason）、无可见正文且无工具调用、或帧畸形时发 FAILED 并以异常终止流；
     * usage 帧缺失时在收尾前补发估算 USAGE。
     *
     * @param request 聊天请求，模型为空时用默认模型
     * @return 流式事件序列，订阅后才真正发起请求
     */
    public Flux<ChatResponse> stream(ChatRequest request) {
        return Flux.<ChatResponse>create(
                        sink -> {
                            AtomicReference<Thread> worker =
                                    new AtomicReference<>(Thread.currentThread());
                            AtomicReference<String> providerRequestId = new AtomicReference<>();
                            sink.onCancel(
                                    () -> {
                                        Thread thread = worker.get();
                                        if (thread != null) thread.interrupt();
                                    });
                            try {
                                HttpRequest httpRequest = buildRequest(request, true);
                                HttpResponse<java.io.InputStream> response =
                                        client.send(
                                                httpRequest,
                                                HttpResponse.BodyHandlers.ofInputStream());
                                providerRequestId.set(
                                        response.headers().firstValue("X-Request-ID").orElse(null));
                                if (response.statusCode() / 100 != 2)
                                    throw providerError(
                                            response.statusCode(),
                                            response.headers()
                                                    .firstValue("Retry-After")
                                                    .orElse(null),
                                            readErrorBody(response.body()));
                                Map<Integer, String> toolIds = new LinkedHashMap<>();
                                Map<Integer, String> toolNames = new LinkedHashMap<>();
                                Map<Integer, StringBuilder> toolArgs = new LinkedHashMap<>();
                                StringBuilder visibleContent = new StringBuilder();
                                boolean toolCallReceived = false;
                                boolean emittedBlock = false;
                                boolean usageEmitted = false;
                                String finishReason = "";
                                int prompt = 0, output = 0, total = 0;
                                boolean estimated = true;
                                String model = resolveModel(request);
                                String requestId =
                                        response.headers().firstValue("X-Request-ID").orElse(null);
                                providerRequestId.set(requestId);
                                try (BufferedReader reader =
                                        new BufferedReader(
                                                new InputStreamReader(
                                                        response.body(), StandardCharsets.UTF_8))) {
                                    String line;
                                    while ((line = reader.readLine()) != null) {
                                        if (!line.startsWith("data:")) continue;
                                        String data = line.substring(5).trim();
                                        if (data.isBlank()) continue;
                                        if ("[DONE]".equals(data)) break;
                                        Map<String, Object> body;
                                        try {
                                            body = JSONUtils.parseObject(data, Map.class);
                                        } catch (RuntimeException ex) {
                                            throw new DeepSeekProviderException(
                                                    "malformed SSE frame", ex);
                                        }
                                        model = string(body.get("model"), model);
                                        requestId = string(body.get("id"), requestId);
                                        providerRequestId.set(requestId);
                                        Map<String, Object> usage = map(body.get("usage"));
                                        if (!usage.isEmpty()) {
                                            prompt = number(usage.get("prompt_tokens"));
                                            output = number(usage.get("completion_tokens"));
                                            total = number(usage.get("total_tokens"));
                                            estimated = false;
                                            sink.next(
                                                    ChatResponse.builder()
                                                            .success(true)
                                                            .eventType("USAGE")
                                                            .platform(PlatformCode.DEEPSEEK.code())
                                                            .model(model)
                                                            .promptTokens(prompt)
                                                            .completionTokens(output)
                                                            .totalTokens(total)
                                                            .estimatedUsage(false)
                                                            .providerRequestId(requestId)
                                                            .build());
                                            usageEmitted = true;
                                        }
                                        Map<String, Object> choice = firstMap(body.get("choices"));
                                        Map<String, Object> delta = map(choice.get("delta"));
                                        if (!delta.isEmpty()) {
                                            if (!emittedBlock) {
                                                sink.next(
                                                        ChatResponse.builder()
                                                                .success(true)
                                                                .eventType("BLOCK_STARTED")
                                                                .platform(PlatformCode.DEEPSEEK.code())
                                                                .model(model)
                                                                .build());
                                                emittedBlock = true;
                                            }
                                            String reasoning =
                                                    string(delta.get("reasoning_content"));
                                            if (!reasoning.isBlank())
                                                sink.next(
                                                        ChatResponse.builder()
                                                                .success(true)
                                                                .eventType("REASONING_DELTA")
                                                                .reasoningContent(reasoning)
                                                                .platform(PlatformCode.DEEPSEEK.code())
                                                                .model(model)
                                                                .providerRequestId(requestId)
                                                                .build());
                                            String text = string(delta.get("content"));
                                            if (!text.isEmpty()) {
                                                visibleContent.append(text);
                                                sink.next(
                                                        ChatResponse.builder()
                                                                .success(true)
                                                                .eventType("DELTA")
                                                                .content(text)
                                                                .platform(PlatformCode.DEEPSEEK.code())
                                                                .model(model)
                                                                .providerRequestId(requestId)
                                                                .build());
                                            }
                                            List<Map<String, Object>> deltas =
                                                    maps(delta.get("tool_calls"));
                                            if (!deltas.isEmpty()) toolCallReceived = true;
                                            for (Map<String, Object> tool : deltas) {
                                                int index = number(tool.get("index"));
                                                String id = string(tool.get("id"));
                                                Map<String, Object> fn = map(tool.get("function"));
                                                String name = string(fn.get("name"));
                                                String args = string(fn.get("arguments"));
                                                if (!id.isBlank()) toolIds.put(index, id);
                                                if (!name.isBlank()) toolNames.put(index, name);
                                                if (!args.isBlank())
                                                    toolArgs.computeIfAbsent(
                                                                    index,
                                                                    ignoredIndex ->
                                                                            new StringBuilder())
                                                            .append(args);
                                                sink.next(
                                                        ChatResponse.builder()
                                                                .success(true)
                                                                .eventType("TOOL_CALL")
                                                                .toolCallId(toolIds.get(index))
                                                                .toolName(toolNames.get(index))
                                                                .toolArguments(args)
                                                                .platform(PlatformCode.DEEPSEEK.code())
                                                                .model(model)
                                                                .providerRequestId(requestId)
                                                                .build());
                                            }
                                        }
                                        String finish = string(choice.get("finish_reason"));
                                        if (!finish.isBlank() && !"null".equals(finish)) {
                                            finishReason = finish;
                                        }
                                    }
                                }
                                if (finishReason.isBlank())
                                    throw new DeepSeekProviderException(
                                            "DeepSeek stream ended before a terminal event");
                                if (!usageEmitted) {
                                    sink.next(
                                            ChatResponse.builder()
                                                    .success(true)
                                                    .eventType("USAGE")
                                                    .platform(PlatformCode.DEEPSEEK.code())
                                                    .model(model)
                                                    .promptTokens(
                                                            prompt == 0
                                                                    ? estimateInput(request)
                                                                    : prompt)
                                                    .completionTokens(output)
                                                    .totalTokens(
                                                            total == 0 ? prompt + output : total)
                                                    .estimatedUsage(estimated)
                                                    .providerRequestId(requestId)
                                                    .finishReason(finishReason)
                                                    .build());
                                }
                                if (visibleContent.isEmpty() && !toolCallReceived)
                                    throw new DeepSeekProviderException(
                                            "DeepSeek returned no visible assistant content");
                                sink.next(
                                        ChatResponse.builder()
                                                .success(true)
                                                .eventType("BLOCK_COMPLETED")
                                                .platform(PlatformCode.DEEPSEEK.code())
                                                .model(model)
                                                .providerRequestId(requestId)
                                                .finishReason(finishReason)
                                                .build());
                                sink.next(
                                        ChatResponse.builder()
                                                .success(true)
                                                .eventType("COMPLETED")
                                                .platform(PlatformCode.DEEPSEEK.code())
                                                .model(model)
                                                .providerRequestId(requestId)
                                                .finishReason(finishReason)
                                                .build());
                                sink.complete();
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                sink.next(
                                        ChatResponse.builder()
                                                .success(false)
                                                .eventType("CANCELLED")
                                                .errorCode(ChatErrorCode.CANCELLED.code())
                                                .platform(PlatformCode.DEEPSEEK.code())
                                                .model(resolveModel(request))
                                                .providerRequestId(providerRequestId.get())
                                                .build());
                                sink.complete();
                            } catch (Throwable ex) {
                                sink.next(
                                        ChatResponse.builder()
                                                .success(false)
                                                .eventType("FAILED")
                                                .errorMessage(
                                                        ex instanceof DeepSeekProviderException
                                                                ? ex.getMessage()
                                                                : "deepseek provider call failed")
                                                .errorCode(ChatErrorCode.classify(ex).code())
                                                .platform(PlatformCode.DEEPSEEK.code())
                                                .model(resolveModel(request))
                                                .providerRequestId(providerRequestId.get())
                                                .build());
                                sink.error(ex);
                            }
                        })
                .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
    }

    private HttpResponse<String> send(ChatRequest request, boolean stream) {
        try {
            HttpResponse<String> response =
                    client.send(
                            buildRequest(request, stream), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2)
                throw providerError(
                        response.statusCode(),
                        response.headers().firstValue("Retry-After").orElse(null),
                        response.body());
            return response;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new DeepSeekProviderException("request interrupted", ex);
        } catch (java.io.IOException ex) {
            throw new DeepSeekProviderException("request failed", ex);
        }
    }

    private String resolveModel(ChatRequest request) {
        String requested = request.getModel();
        return requested == null || requested.isBlank() ? defaultModel : requested;
    }

    private HttpRequest buildRequest(ChatRequest request, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", resolveModel(request));
        body.put("messages", request.getMessages().stream().map(this::message).toList());
        body.put("stream", stream);
        if (stream) body.put("stream_options", Map.of("include_usage", true));
        if (request.getTemperature() != null) body.put("temperature", request.getTemperature());
        if (request.getMaxOutputTokens() != null)
            body.put("max_tokens", request.getMaxOutputTokens());
        if (request.getReasoningEffort() != null && !request.getReasoningEffort().isBlank())
            body.put("reasoning_effort", request.getReasoningEffort());
        if (request.getTools() != null && !request.getTools().isEmpty())
            body.put(
                    "tools",
                    request.getTools().stream()
                            .map(
                                    tool ->
                                            Map.of(
                                                    "type",
                                                    "function",
                                                    "function",
                                                    Map.of(
                                                            "name",
                                                            tool.name(),
                                                            "description",
                                                            Objects.toString(
                                                                    tool.description(), ""),
                                                            "parameters",
                                                            JSONUtils.parseObject(
                                                                    Objects.toString(
                                                                            tool.parametersJson(),
                                                                            "{}"),
                                                                    Map.class))))
                            .toList());
        return HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(requestTimeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSONUtils.toJsonString(body)))
                .build();
    }

    private Map<String, Object> message(ChatMessage message) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("role", message.role().toLowerCase());
        List<Object> parts = new ArrayList<>();
        List<Object> toolCalls = new ArrayList<>();
        StringBuilder reasoning = new StringBuilder();
        boolean toolResult = false;
        for (ChatMessage.ContentPart part : message.content()) {
            if ("tool_call".equalsIgnoreCase(part.type())) {
                toolCalls.add(
                        Map.of(
                                "id",
                                Objects.toString(part.toolCallId(), "tool"),
                                "type",
                                "function",
                                "function",
                                Map.of(
                                        "name",
                                        Objects.toString(part.toolName(), "tool"),
                                        "arguments",
                                        Objects.toString(part.toolArguments(), "{}"))));
            } else if ("tool_result".equalsIgnoreCase(part.type())) {
                value.put("role", "tool");
                value.put("tool_call_id", Objects.toString(part.toolCallId(), "tool"));
                parts.add(Objects.toString(part.text(), ""));
                toolResult = true;
            } else if ("reasoning".equalsIgnoreCase(part.type())) {
                if (part.text() != null) reasoning.append(part.text());
            } else if ("text".equalsIgnoreCase(part.type())) {
                parts.add(Objects.toString(part.text(), ""));
            } else if ("image".equalsIgnoreCase(part.type())) {
                if (part.uri() == null || part.uri().isBlank())
                    throw new IllegalArgumentException("image content requires a uri");
                parts.add(Map.of("type", "image_url", "image_url", Map.of("url", part.uri())));
            } else if ("audio".equalsIgnoreCase(part.type())
                    || "file".equalsIgnoreCase(part.type())) {
                throw new IllegalArgumentException(
                        "DeepSeek does not support " + part.type() + " content parts");
            } else {
                throw new IllegalArgumentException(
                        "unsupported DeepSeek content part: " + part.type());
            }
        }
        value.put(
                "content",
                parts.isEmpty()
                        ? ""
                        : parts.size() == 1 && parts.get(0) instanceof String
                                ? parts.get(0)
                                : parts);
        if (!toolCalls.isEmpty()) value.put("tool_calls", toolCalls);
        if (!reasoning.isEmpty()) value.put("reasoning_content", reasoning.toString());
        if (toolResult && parts.isEmpty()) value.put("content", "");
        return value;
    }

    private Map<String, Object> parseBody(HttpResponse<String> response) {
        try {
            Map<String, Object> body = JSONUtils.parseObject(response.body(), Map.class);
            if (body == null || body.isEmpty())
                throw new IllegalArgumentException("empty response body");
            return body;
        } catch (RuntimeException ex) {
            throw new DeepSeekProviderException("malformed response", ex);
        }
    }

    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static List<Map<String, Object>> maps(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream()
                .filter(v -> v instanceof Map<?, ?>)
                .map(v -> (Map<String, Object>) v)
                .toList();
    }

    private static Map<String, Object> firstMap(Object value) {
        return maps(value).stream().findFirst().orElse(Map.of());
    }

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String string(Object value, String fallback) {
        String s = string(value);
        return s.isBlank() ? Objects.toString(fallback, "") : s;
    }

    private static int number(Object value) {
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(string(value));
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static List<ChatResponse.ToolCall> parseToolCalls(Object value) {
        return maps(value).stream()
                .map(
                        call -> {
                            Map<String, Object> fn = map(call.get("function"));
                            return new ChatResponse.ToolCall(
                                    string(call.get("id")),
                                    string(fn.get("name")),
                                    string(fn.get("arguments")));
                        })
                .toList();
    }

    private static int estimateInput(ChatRequest request) {
        return Math.max(
                1,
                request.getMessages().stream()
                        .mapToInt(
                                m ->
                                        m.content().stream()
                                                        .map(ChatMessage.ContentPart::text)
                                                        .filter(Objects::nonNull)
                                                        .mapToInt(TokenEstimator::estimateTokens)
                                                        .sum())
                        .sum());
    }

    private static final int MAX_ERROR_DETAIL_LENGTH = 500;
    private static final Pattern BEARER_TOKEN =
            Pattern.compile("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern API_KEY_VALUE =
            Pattern.compile(
                    "(?i)(api[_-]?key|authorization|access[_-]?token)"
                            + "(\\s*[:=]\\s*)[^\\s,;\"}]+");
    private static final Pattern SK_KEY = Pattern.compile("sk-[A-Za-z0-9_-]{8,}");

    /**
     * 组装上游非 2xx 异常：保留状态码与 Retry-After，并解析响应体
     * {@code error.code/error.message}（无结构化错误时用脱敏截断的原文），
     * 使 401/429/400 的具体原因（余额不足、模型不存在、参数非法）可定位。
     * 消息以 {@code DeepSeek HTTP <status>} 开头，保持 ChatErrorCode 按状态码分类。
     */
    private static DeepSeekProviderException providerError(
            int status, String retryAfter, String responseBody) {
        String errorCode = null;
        String detail = null;
        if (responseBody != null && !responseBody.isBlank()) {
            try {
                Map<String, Object> body = JSONUtils.parseObject(responseBody, Map.class);
                Object error = body == null ? null : body.get("error");
                if (error instanceof Map<?, ?> errorMap) {
                    errorCode = string(errorMap.get("code"));
                    if (errorCode.isBlank()) errorCode = string(errorMap.get("type"));
                    detail = string(errorMap.get("message"));
                } else if (error != null) {
                    detail = string(error);
                }
                if (detail == null || detail.isBlank()) {
                    detail = string(body == null ? null : body.get("message"));
                }
            } catch (RuntimeException ignored) {
                // 非 JSON 错误体走原文脱敏截断分支。
            }
            if (detail == null || detail.isBlank()) detail = responseBody;
        }
        StringBuilder message = new StringBuilder("DeepSeek HTTP ").append(status);
        if (errorCode != null && !errorCode.isBlank()) {
            message.append(" error.code=").append(sanitize(errorCode));
        }
        if (detail != null && !detail.isBlank()) {
            message.append(" error.message=").append(sanitize(detail));
        }
        if (retryAfter != null && !retryAfter.isBlank()) {
            message.append(" retry-after=").append(sanitize(retryAfter));
        }
        return new DeepSeekProviderException(
                message.toString(),
                status,
                errorCode == null || errorCode.isBlank() ? null : sanitize(errorCode));
    }

    /** 读取流式错误响应体（上限 8KB）并关闭流；读取失败返回空串，不掩盖 HTTP 状态本身。 */
    private static String readErrorBody(java.io.InputStream body) {
        if (body == null) return "";
        try (body) {
            return new String(body.readNBytes(8192), StandardCharsets.UTF_8);
        } catch (java.io.IOException ignored) {
            return "";
        }
    }

    /** 脱敏并截断上游错误详情：抹除 Bearer/sk- 密钥与 api_key 类字段值，去控制字符，上限 500 字符。 */
    private static String sanitize(String value) {
        String cleaned =
                SK_KEY.matcher(
                                API_KEY_VALUE
                                        .matcher(
                                                BEARER_TOKEN.matcher(value)
                                                        .replaceAll("Bearer ***"))
                                        .replaceAll("$1$2***"))
                        .replaceAll("sk-***")
                        .replaceAll("\\p{Cntrl}", " ")
                        .trim();
        return cleaned.length() <= MAX_ERROR_DETAIL_LENGTH
                ? cleaned
                : cleaned.substring(0, MAX_ERROR_DETAIL_LENGTH) + "...";
    }

    /**
     * DeepSeek 调用失败异常：HTTP 非 2xx、响应/SSE 帧畸形、流提前结束或请求中断时抛出。
     * HTTP 失败时携带状态码与上游 error.code，消息含脱敏截断的上游 error.message。
     *
     * <p>类型保留：{@link #statusCode()} 参与生成失败分类（ChatErrorCode 反射读取），
     * 且流式重试按本类型判定。整型码取 500 保持逃逸映射不变：收敛前它落入全局
     * 处理器兜底分支返回 500 通用文案，5xx 业务码同样只回通用文案、不回显消息。
     */
    public static final class DeepSeekProviderException extends BaseBizException {
        /**
         * 序列化版本号。
         */
        @Serial private static final long serialVersionUID = 1L;

        /** 上游 HTTP 状态码；非 HTTP 失败为 0。 */
        private final int statusCode;
        /** 上游 error.code（脱敏后）；无结构化错误码时为 null。 */
        private final String errorCode;

        /**
         * 以失败说明创建异常。
         *
         * @param message 失败说明，如 HTTP 状态码或流提前结束原因
         */
        public DeepSeekProviderException(String message) {
            this(message, 0, null);
        }

        /**
         * 以失败说明与底层原因创建异常。
         *
         * @param message 失败说明
         * @param cause 底层异常，如 IO 或解析异常
         */
        public DeepSeekProviderException(String message, Throwable cause) {
            super(message, 500, cause);
            this.statusCode = 0;
            this.errorCode = null;
        }

        private DeepSeekProviderException(String message, int statusCode, String errorCode) {
            super(message, 500);
            this.statusCode = statusCode;
            this.errorCode = errorCode;
        }

        /**
         * 上游 HTTP 状态码，ChatErrorCode 据此分类；非 HTTP 失败为 0。
         *
         * @return HTTP 状态码或 0
         */
        public int statusCode() {
            return statusCode;
        }

        /**
         * 上游 error.code（脱敏后）。
         *
         * @return 上游错误码，无结构化错误码时为 null
         */
        public String errorCode() {
            return errorCode;
        }
    }
}
