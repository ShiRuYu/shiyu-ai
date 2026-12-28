package com.shiyu.ai.model.implementation.infrastructure.chat.impl;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatErrorCode;
import com.shiyu.ai.model.contract.model.ChatResponse;
import com.shiyu.ai.model.implementation.domain.event.ModelCallEvent;
import com.shiyu.ai.model.implementation.infrastructure.chat.cancellation.ProviderRequestCancellation;
import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;
import com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformPreflightChecker;
import com.shiyu.ai.model.implementation.infrastructure.preflight.PlatformUnavailableException;
import com.shiyu.ai.model.implementation.infrastructure.service.ModelManager;
import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelProviderCapabilities;
import com.shiyu.ai.model.implementation.infrastructure.gateway.model.ModelRoutePolicy;
import com.shiyu.ai.model.implementation.infrastructure.gateway.service.ModelRouter;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.AudioContent;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.request.ChatRequest.Builder;
import dev.langchain4j.model.chat.response.PartialToolCall;
import dev.langchain4j.model.chat.response.StreamingChatResponseHandler;
import dev.langchain4j.model.output.TokenUsage;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 聊天引擎实现：校验请求、绑定租户作用域后，按是否带路由策略分发到
 * ModelRouter 的 fallback 执行或直连平台适配器。
 *
 * <p>原生执行平台（如 DeepSeek）直接返回平台响应；其余平台经 LangChain4j
 * 模型对象执行，消息/工具在此翻译、响应与流式事件在此组装。
 * 同步失败统一返回脱敏的失败响应，流式校验失败以 Flux.error 终止；
 * 每次调用发布 ModelCallEvent 用量事件，usage 缺失时本地估算。
 */
@Slf4j
@Service
public class ChatEngineImpl implements ChatEngine {
    /**
     * 平台适配器注册表，按平台代码取适配器。
     */
    private final ModelManager modelManager;
    /**
     * 模型调用用量事件发布器。
     */
    private final ApplicationEventPublisher eventPublisher;
    /**
     * 租户路由策略执行器，带 modelRouteId 的请求经它选模型与 fallback。
     */
    private final ModelRouter modelRouter;
    /**
     * 对话前平台预检器：生成前探活目标平台，不可用快速失败且不计配额。
     */
    private final PlatformPreflightChecker preflightChecker;

    /**
     * 装配聊天引擎。
     *
     * @param modelManager 平台适配器注册表
     * @param eventPublisher 用量事件发布器
     * @param modelRouter 模型路由器
     */
    @Autowired
    public ChatEngineImpl(
            ModelManager modelManager,
            ApplicationEventPublisher eventPublisher,
            ModelRouter modelRouter,
            PlatformPreflightChecker preflightChecker) {
        this.modelManager = modelManager;
        this.eventPublisher = eventPublisher;
        this.modelRouter = modelRouter;
        this.preflightChecker = preflightChecker;
    }

    /**
     * 以默认预检器装配聊天引擎，供测试与手工装配使用。
     *
     * @param modelManager 平台适配器注册表
     * @param eventPublisher 用量事件发布器
     * @param modelRouter 模型路由器
     */
    public ChatEngineImpl(
            ModelManager modelManager,
            ApplicationEventPublisher eventPublisher,
            ModelRouter modelRouter) {
        this(modelManager, eventPublisher, modelRouter, new PlatformPreflightChecker());
    }

    /**
     * 以空路由器（无策略仓储、无派生目录）装配聊天引擎，供不走路由的场景或测试使用。
     *
     * @param modelManager 平台适配器注册表
     * @param eventPublisher 用量事件发布器
     */
    public ChatEngineImpl(ModelManager modelManager, ApplicationEventPublisher eventPublisher) {
        this(modelManager, eventPublisher, new ModelRouter());
    }

    /**
     * 同步执行一次聊天：先校验平台、消息与内容部件，再在请求租户作用域内执行。
     *
     * <p>带 modelRouteId 且能解析租户时走路由 fallback，否则直连请求平台
     * （platform=default 时解析为默认平台）；校验或调用失败不抛异常，
     * 返回 success=false 的脱敏失败响应。
     *
     * @param request 聊天请求，须带 platform、tenantId 与非空 messages
     * @return 模型响应，或失败响应
     */
    @Override
    public ChatResponse chat(com.shiyu.ai.model.contract.model.ChatRequest request) {
        String error = validate(request);
        if (error != null) return error(error, request, ChatErrorCode.VALIDATION_ERROR);
        return TenantScope.withTenant(new TenantId(request.getTenantId()),
                () -> chatForTenant(request));
    }

    /**
     * 将已校验的请求租户绑定到当前线程后调用模型。
     *
     * @param request 已校验的聊天请求
     * @return 模型响应或经过脱敏处理的失败结果
     */
    private ChatResponse chatForTenant(ChatRequest request) {
        long started = System.currentTimeMillis();
        if (request.getModelRouteId() != null
                && !request.getModelRouteId().isBlank()
                && routeTenant(request) != null) {
            try {
                return routedChat(request, started);
            } catch (Exception ex) {
                PlatformUnavailableException unavailable = findUnavailable(ex);
                if (unavailable != null) {
                    return error(unavailable.getMessage(), request, unavailable.getErrorCode());
                }
                log.error(
                        "model route failed route={} tenantId={} generationRunId={}"
                                + " platform={} model={}",
                        request.getModelRouteId(),
                        request.getTenantId(),
                        request.getGenerationRunId(),
                        request.getPlatform(),
                        request.getModel(),
                        ex);
                return error("model call failed", request, ChatErrorCode.classify(ex));
            }
        }
        try {
            ChatRequest resolved = resolveRequest(request, false);
            return executeSync(resolved, started);
        } catch (PlatformUnavailableException ex) {
            return error(ex.getMessage(), request, ex.getErrorCode());
        } catch (Exception ex) {
            log.error(
                    "model chat failed platform={} model={} tenantId={} generationRunId={}",
                    request.getPlatform(),
                    request.getModel(),
                    request.getTenantId(),
                    request.getGenerationRunId(),
                    ex);
            return error("model call failed", request, ChatErrorCode.classify(ex));
        }
    }

    /**
     * 同步执行一次已解析平台的聊天请求并发布用量事件。
     *
     * <p>原生执行适配器（例如 DeepSeek）直接返回平台响应；其余平台经 LangChain4j
     * 模型对象执行并在此组装响应。直连与路由两条入口共用本方法，用量发布与
     * 响应组装只保留一份。
     *
     * @param resolved 已解析平台与模型的聊天请求
     * @param started 调用开始时间戳（毫秒），用于用量事件耗时
     * @return 模型响应
     */
    private ChatResponse executeSync(ChatRequest resolved, long started) {
        ModelAdapter adapter = modelManager.getAdapter(resolved.getPlatform());
        preflightChecker.requireAvailable(adapter, resolved.getTenantId());
        if (adapter.supportsNativeChat()) {
            ChatResponse response = adapter.chat(resolved);
            publishUsageValues(resolved, response, started);
            return response;
        }
        ChatModel model = adapter.getChatModel(resolved.getModel());
        if (model == null)
            throw new IllegalStateException(
                    "model is unavailable: platform="
                            + resolved.getPlatform()
                            + " model="
                            + resolved.getModel());
        dev.langchain4j.model.chat.response.ChatResponse response =
                model.chat(nativeRequest(resolved));
        TokenUsage usage = response.tokenUsage();
        String actual =
                response.modelName() == null ? resolved.getModel() : response.modelName();
        publishUsage(resolved, actual, usage, started);
        String content =
                response.aiMessage() == null
                        ? ""
                        : Objects.toString(response.aiMessage().text(), "");
        List<ChatResponse.ToolCall> toolCalls =
                response.aiMessage() == null
                        ? List.of()
                        : response.aiMessage().toolExecutionRequests().stream()
                                .map(
                                        call ->
                                                new ChatResponse.ToolCall(
                                                        call.id(),
                                                        call.name(),
                                                        call.arguments()))
                                .toList();
        int promptTokens = usage == null ? estimateInput(resolved) : input(usage);
        int completionTokens = usage == null ? estimate(content) : output(usage);
        return ChatResponse.builder()
                .success(true)
                .eventType("COMPLETED")
                .content(content)
                .platform(resolved.getPlatform())
                .model(actual)
                .promptTokens(promptTokens)
                .completionTokens(completionTokens)
                .totalTokens(usage == null ? promptTokens + completionTokens : total(usage))
                .estimatedUsage(usage == null)
                .toolCalls(toolCalls)
                .build();
    }

    private ChatResponse routedChat(ChatRequest request, long started) {
        java.util.Set<String> required = new java.util.HashSet<>(java.util.Set.of("chat"));
        if (request.getTools() != null && !request.getTools().isEmpty()) required.add("tool_calls");
        TenantId tenantId = routeTenant(request);
        ModelRoutePolicy policy = modelRouter.requirePolicy(request.getModelRouteId(), tenantId);
        ChatResponse result =
                modelRouter.executeWithFallback(
                        request.getModelRouteId(),
                        tenantId,
                        required,
                        candidate ->
                                TenantScope.withTenant(
                                    tenantId,
                                    () ->
                                            executeSync(
                                                    routeRequest(
                                                            request, candidate, policy, false),
                                                    started)));
        return result;
    }

    /**
     * 流式执行一次聊天，发出 BLOCK_STARTED / DELTA / REASONING_DELTA / TOOL_CALL /
     * USAGE / BLOCK_COMPLETED / COMPLETED 等事件；原生平台透传其事件序列。
     *
     * <p>校验失败直接以 Flux.error 终止；带 modelRouteId 时走路由流式 fallback
     * （已发出可见输出后不再切换候选）；订阅取消会取消对平台的请求。
     *
     * @param request 聊天请求，须带 platform、tenantId 与非空 messages
     * @return 流式响应事件序列
     */
    @Override
    public Flux<ChatResponse> stream(ChatRequest request) {
        String error = validate(request);
        if (error != null) return Flux.error(new IllegalArgumentException(error));
        if (request.getModelRouteId() != null
                && !request.getModelRouteId().isBlank()
                && routeTenant(request) != null) {
            return routedStream(request);
        }
        return Flux.defer(
                () -> TenantScope.withTenant(new TenantId(request.getTenantId()), () -> {
                    Sinks.Many<ChatResponse> sink = Sinks.many().unicast().onBackpressureBuffer();
                    long started = System.currentTimeMillis();
                    AtomicBoolean emittedDelta = new AtomicBoolean();
                    ProviderRequestCancellation cancellation =
                            new ProviderRequestCancellation();
                    try {
                        ChatRequest resolved = resolveRequest(request, true);
                        ModelAdapter adapter = modelManager.getAdapter(resolved.getPlatform());
                        try {
                            preflightChecker.requireAvailable(adapter, resolved.getTenantId());
                        } catch (PlatformUnavailableException unavailable) {
                            // FAILED 事件供 Chat 前端展示，error 信号供 Agent 流式节点感知。
                            return Flux.concat(
                                    Flux.just(failedEvent(resolved, unavailable)),
                                    Flux.error(unavailable));
                        }
                        if (adapter.supportsNativeChat()) {
                            return adapter.stream(resolved)
                                    .doOnNext(
                                            event -> {
                                                if ("USAGE".equals(event.getEventType()))
                                                    publishUsageValues(resolved, event, started);
                                            })
                                    .doOnError(
                                            streamError ->
                                                    log.error(
                                                            "model stream failed platform={}"
                                                                    + " model={} tenantId={}"
                                                                    + " generationRunId={}",
                                                            resolved.getPlatform(),
                                                            resolved.getModel(),
                                                            request.getTenantId(),
                                                            request.getGenerationRunId(),
                                                            streamError));
                        }
                        StreamingChatModel model =
                                adapter.getStreamingChatModel(resolved.getModel());
                        if (model == null)
                            return Flux.error(
                                    new IllegalStateException(
                                            "streaming model is unavailable: platform="
                                                    + resolved.getPlatform()
                                                    + " model="
                                                    + resolved.getModel()));
                        String actual = resolved.getModel();
                        sink.tryEmitNext(
                                ChatResponse.builder()
                                        .success(true)
                                        .eventType("BLOCK_STARTED")
                                        .blockIndex(0)
                                        .platform(resolved.getPlatform())
                                        .model(actual)
                                        .build());
                        ProviderRequestCancellation.Scope cancellationScope =
                                ProviderRequestCancellation.enter(cancellation);
                        try {
                            model.chat(
                                nativeRequest(resolved),
                                new StreamingChatResponseHandler() {
                                    /**
                                     * 将模型返回的非空文本片段转成对客户端可见的 DELTA 事件。
                                     *
                                     * @param text 本次收到的文本片段
                                     */
                                    @Override
                                    public void onPartialResponse(String text) {
                                        if (text == null || text.isEmpty()) return;
                                        emittedDelta.set(true);
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(true)
                                                        .eventType("DELTA")
                                                        .content(text)
                                                        .platform(resolved.getPlatform())
                                                        .model(actual)
                                                        .build());
                                    }

                                    /**
                                     * 将模型的非空思考片段转成 REASONING_DELTA 事件。
                                     *
                                     * @param thinking 本次收到的思考片段
                                     */
                                    @Override
                                    public void onPartialThinking(
                                            dev.langchain4j.model.chat.response.PartialThinking
                                                    thinking) {
                                        if (thinking == null
                                                || thinking.text() == null
                                                || thinking.text().isEmpty()) return;
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(true)
                                                        .eventType("REASONING_DELTA")
                                                        .reasoningContent(thinking.text())
                                                        .platform(resolved.getPlatform())
                                                        .model(actual)
                                                        .build());
                                    }

                                    /**
                                     * 将工具调用片段的标识、名称和参数发给流式订阅方。
                                     *
                                     * @param call 模型返回的工具调用片段
                                     */
                                    @Override
                                    public void onPartialToolCall(PartialToolCall call) {
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(true)
                                                        .eventType("TOOL_CALL")
                                                        .platform(resolved.getPlatform())
                                                        .model(actual)
                                                        .toolCallId(call.id())
                                                        .toolName(call.name())
                                                        .toolArguments(call.partialArguments())
                                                        .build());
                                    }

                                    /**
                                     * 汇总令牌用量和最终回复，并结束本次模型输出流。
                                     *
                                     * @param response 模型返回的完整响应
                                     */
                                    @Override
                                    public void onCompleteResponse(
                                            dev.langchain4j.model.chat.response.ChatResponse
                                                    response) {
                                        TokenUsage usage = response.tokenUsage();
                                        publishUsage(
                                                resolved,
                                                response.modelName() == null
                                                        ? actual
                                                        : response.modelName(),
                                                usage,
                                                started);
                                        String content =
                                                response.aiMessage() == null
                                                        ? ""
                                                        : Objects.toString(
                                                                response.aiMessage().text(), "");
                                        String thinking =
                                                response.aiMessage() == null
                                                        ? null
                                                        : response.aiMessage().thinking();
                                        // through
                                        // clients
                                        // thinking.
                                        if (!emittedDelta.get() && !content.isBlank()) {
                                            emittedDelta.set(true);
                                            sink.tryEmitNext(
                                                    ChatResponse.builder()
                                                            .success(true)
                                                            .eventType("DELTA")
                                                            .content(content)
                                                            .platform(request.getPlatform())
                                                            .model(actual)
                                                            .build());
                                        }
                                        int promptTokens =
                                                usage == null
                                                        ? estimateInput(request)
                                                        : input(usage);
                                        int completionTokens =
                                                usage == null ? estimate(content) : output(usage);
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(true)
                                                        .eventType("USAGE")
                                                        .platform(request.getPlatform())
                                                        .model(actual)
                                                        .promptTokens(promptTokens)
                                                        .completionTokens(completionTokens)
                                                        .totalTokens(
                                                                usage == null
                                                                        ? promptTokens
                                                                                + completionTokens
                                                                        : total(usage))
                                                        .estimatedUsage(usage == null)
                                                        .providerRequestId(response.id())
                                                        .finishReason(
                                                                response.finishReason() == null
                                                                        ? null
                                                                        : response.finishReason()
                                                                                .name())
                                                        .build());
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(true)
                                                        .eventType("BLOCK_COMPLETED")
                                                        .content(content)
                                                        .reasoningContent(thinking)
                                                        .platform(request.getPlatform())
                                                        .model(actual)
                                                        .providerRequestId(response.id())
                                                        .finishReason(
                                                                response.finishReason() == null
                                                                        ? null
                                                                        : response.finishReason()
                                                                                .name())
                                                        .build());
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(true)
                                                        .eventType("COMPLETED")
                                                        .platform(request.getPlatform())
                                                        .model(actual)
                                                        .providerRequestId(response.id())
                                                        .finishReason(
                                                                response.finishReason() == null
                                                                        ? null
                                                                        : response.finishReason()
                                                                                .name())
                                                        .build());
                                        sink.tryEmitComplete();
                                    }

                                    /**
                                     * 向订阅方发布模型调用失败事件并终止输出流。
                                     *
                                     * @param throwable 模型调用产生的异常
                                     */
                                    @Override
                                    public void onError(Throwable throwable) {
                                        log.error(
                                                "model stream failed platform={} model={}"
                                                        + " tenantId={} generationRunId={}",
                                                resolved.getPlatform(),
                                                actual,
                                                request.getTenantId(),
                                                request.getGenerationRunId(),
                                                throwable);
                                        sink.tryEmitNext(
                                                ChatResponse.builder()
                                                        .success(false)
                                                        .eventType("FAILED")
                                                        .errorMessage("model call failed")
                                                        .errorCode(
                                                                ChatErrorCode.classify(throwable)
                                                                        .code())
                                                        .platform(request.getPlatform())
                                                        .model(actual)
                                                        .build());
                                        sink.tryEmitError(throwable);
                                    }
                                });
                        } finally {
                            cancellationScope.close();
                        }
                    } catch (Throwable throwable) {
                        log.error(
                                "model stream failed platform={} model={} tenantId={}"
                                        + " generationRunId={}",
                                request.getPlatform(),
                                request.getModel(),
                                request.getTenantId(),
                                request.getGenerationRunId(),
                                throwable);
                        sink.tryEmitError(throwable);
                    }
                    return sink.asFlux()
                            .doFinally(ignored -> cancellation.cancel())
                            .subscribeOn(Schedulers.boundedElastic());
                }));
    }

    private Flux<ChatResponse> routedStream(ChatRequest request) {
        return Flux.defer(() -> routedStreamAttempt(request));
    }

    private Flux<ChatResponse> routedStreamAttempt(ChatRequest request) {
        java.util.Set<String> required = new java.util.HashSet<>(java.util.Set.of("stream"));
        if (request.getTools() != null && !request.getTools().isEmpty()) required.add("tool_calls");
        TenantId tenantId = routeTenant(request);
        List<ModelProviderCapabilities> candidates =
                modelRouter.candidates(request.getModelRouteId(), tenantId, required);
        if (candidates.isEmpty())
            return Flux.error(
                    new IllegalStateException("no healthy model matches required capabilities"));
        ModelRoutePolicy policy = modelRouter.requirePolicy(request.getModelRouteId(), tenantId);
        java.util.concurrent.atomic.AtomicBoolean visibleOutput =
                new java.util.concurrent.atomic.AtomicBoolean();
        java.util.function.BiFunction<Integer, List<Throwable>, Flux<ChatResponse>> attempt =
                new java.util.function.BiFunction<>() {
                    /**
                     * 从第 index 个候选起尝试流式调用：熔断探测名额拿不到或未出可见输出即失败时，
                     * 策略允许 fallback 则递归试下一候选；已发出 DELTA/REASONING_DELTA/TOOL_CALL 后失败不再切换。
                     * 每候选失败打 warn 并记入 failures，终局异常以 suppressed 汇总前序失败。
                     *
                     * @param index 候选下标
                     * @param failures 前序候选失败（按尝试顺序）
                     * @return 该候选（或后续 fallback 候选）的流式事件
                     */
                    @Override
                    public Flux<ChatResponse> apply(Integer index, List<Throwable> failures) {
                        ModelProviderCapabilities candidate = candidates.get(index);
                        if (!modelRouter.tryAcquire(tenantId, candidate)) {
                            log.warn(
                                    "model route stream candidate skipped (circuit probe busy)"
                                            + " route={} tenantId={} provider={} model={}",
                                    request.getModelRouteId(),
                                    request.getTenantId(),
                                    candidate.provider(),
                                    candidate.model());
                            if (policy.fallbackOnError() && index + 1 < candidates.size())
                                return apply(index + 1, failures);
                            return Flux.error(
                                    withSuppressed(
                                            new IllegalStateException(
                                                    "no healthy model matches required"
                                                            + " capabilities"),
                                            failures));
                        }
                        ChatRequest routedRequest =
                                routeRequest(request, candidate, policy, true);
                        boolean fallbackRemains =
                                policy.fallbackOnError() && index + 1 < candidates.size();
                        Flux<ChatResponse> current =
                                routeTimeout(
                                                ChatEngineImpl.this.stream(routedRequest),
                                                policy.timeoutMs())
                                        // 还有 fallback 候选时吞掉中间 FAILED 事件，
                                        // 避免 Chat 侧提前落失败终态；终局候选的 FAILED 正常透传。
                                        .filter(
                                                event ->
                                                        !fallbackRemains
                                                                || !"FAILED"
                                                                        .equals(
                                                                                event
                                                                                        .getEventType()))
                                        .doOnNext(
                                                event -> {
                                                    if ("DELTA".equals(event.getEventType())
                                                            || "REASONING_DELTA"
                                                                    .equals(event.getEventType())
                                                            || "TOOL_CALL"
                                                                    .equals(event.getEventType()))
                                                        visibleOutput.set(true);
                                                })
                                        .doOnError(
                                                error -> {
                                                    log.warn(
                                                            "model route stream candidate failed"
                                                                    + " route={} tenantId={}"
                                                                    + " provider={} model={}"
                                                                    + " errorCode={}",
                                                            request.getModelRouteId(),
                                                            request.getTenantId(),
                                                            candidate.provider(),
                                                            candidate.model(),
                                                            ChatErrorCode.classify(error).code(),
                                                            error);
                                                    modelRouter.markFailure(
                                                            tenantId,
                                                            candidate.provider(),
                                                            candidate.model(),
                                                            ChatErrorCode.classify(error).code());
                                                })
                                        .doOnComplete(
                                                () ->
                                                        modelRouter.markSuccess(
                                                                tenantId, candidate));
                        if (!policy.fallbackOnError() || index + 1 >= candidates.size())
                            return current.onErrorResume(
                                    error -> Flux.error(withSuppressed(error, failures)));
                        return current.onErrorResume(
                                error -> {
                                    if (visibleOutput.get()) {
                                        return Flux.error(withSuppressed(error, failures));
                                    }
                                    List<Throwable> nextFailures =
                                            new java.util.ArrayList<>(failures);
                                    nextFailures.add(error);
                                    return apply(index + 1, nextFailures);
                                });
                    }
                };
        return attempt.apply(0, List.of());
    }

    /** 把前序候选失败以 suppressed 附到终局异常上（跳过自身与重复），返回原异常。 */
    private static Throwable withSuppressed(Throwable error, List<Throwable> failures) {
        for (Throwable failure : failures) {
            if (failure != error
                    && !java.util.Arrays.asList(error.getSuppressed()).contains(failure)) {
                error.addSuppressed(failure);
            }
        }
        return error;
    }

    private Flux<ChatResponse> routeTimeout(Flux<ChatResponse> source, int timeoutMs) {
        return Flux.defer(
                () -> {
                    Instant deadline = Instant.now().plusMillis(timeoutMs);
                    return source.timeout(
                            Mono.delay(Duration.ofMillis(timeoutMs)),
                            ignored -> {
                                Duration remaining = Duration.between(Instant.now(), deadline);
                                return Mono.delay(
                                        remaining.isNegative() ? Duration.ZERO : remaining);
                            });
                });
    }

    private ChatRequest routeRequest(
            ChatRequest request,
            ModelProviderCapabilities candidate,
            ModelRoutePolicy policy,
            boolean clearRoute) {
        ChatRequest resolved =
                clearRoute
                        ? copyWithoutRoute(request, candidate.provider(), candidate.model())
                        : copyWithModel(request, candidate.provider(), candidate.model());
        long maxOutputTokens = Math.min(policy.maxTokens(), candidate.maxOutputTokens());
        if (request.getMaxOutputTokens() != null && request.getMaxOutputTokens() > 0)
            maxOutputTokens = Math.min(maxOutputTokens, request.getMaxOutputTokens());
        resolved.setMaxOutputTokens((int) maxOutputTokens);
        return resolved;
    }

    private dev.langchain4j.model.chat.request.ChatRequest nativeRequest(ChatRequest request) {
        Builder builder =
                dev.langchain4j.model.chat.request.ChatRequest.builder()
                        .messages(request.getMessages().stream().map(this::nativeMessage).toList())
                        .modelName(request.getModel());
        if (request.getTemperature() != null) builder.temperature(request.getTemperature());
        if (request.getMaxOutputTokens() != null)
            builder.maxOutputTokens(request.getMaxOutputTokens());
        if (request.getTools() != null && !request.getTools().isEmpty()) {
            builder.toolSpecifications(request.getTools().stream().map(this::nativeTool).toList());
        }
        return builder.build();
    }

    private ChatRequest resolveRequest(ChatRequest request, boolean streaming) {
        if ("default".equalsIgnoreCase(request.getPlatform())) {
            String platform = modelManager.getDefaultPlatform();
            if (platform == null || platform.isBlank()
                    || "default".equalsIgnoreCase(platform)) {
                throw new IllegalStateException("default model platform is unavailable");
            }
            return copyWithoutRoute(request, platform, request.getModel());
        }
        return request;
    }

    private ChatRequest copyWithModel(ChatRequest request, String platform, String model) {
        return ChatRequest.builder()
                .platform(platform)
                .model(model)
                .generationRunId(request.getGenerationRunId())
                .modelRouteId(request.getModelRouteId())
                .tenantId(request.getTenantId())
                .userId(request.getUserId())
                .messages(request.getMessages())
                .chatType(request.getChatType())
                .temperature(request.getTemperature())
                .maxOutputTokens(request.getMaxOutputTokens())
                .reasoningEffort(request.getReasoningEffort())
                .tools(request.getTools())
                .build();
    }

    private ChatRequest copyWithoutRoute(ChatRequest request, String platform, String model) {
        return ChatRequest.builder()
                .platform(platform)
                .model(model)
                .generationRunId(request.getGenerationRunId())
                .tenantId(request.getTenantId())
                .userId(request.getUserId())
                .messages(request.getMessages())
                .chatType(request.getChatType())
                .temperature(request.getTemperature())
                .maxOutputTokens(request.getMaxOutputTokens())
                .reasoningEffort(request.getReasoningEffort())
                .tools(request.getTools())
                .build();
    }

    private ToolSpecification nativeTool(ChatRequest.ToolDefinition tool) {
        if (tool == null || tool.name() == null || tool.name().isBlank()) {
            throw new IllegalArgumentException("tool name is required");
        }
        String parameters =
                tool.parametersJson() == null || tool.parametersJson().isBlank()
                        ? "{}"
                        : tool.parametersJson();
        String json =
                com.shiyu.ai.common.foundation.utils.JSONUtils.toJsonString(
                        java.util.Map.of(
                                "name",
                                tool.name(),
                                "description",
                                tool.description() == null ? "" : tool.description(),
                                "parameters",
                                com.shiyu.ai.common.foundation.utils.JSONUtils.parseObject(
                                        parameters, java.util.Map.class)));
        return ToolSpecification.fromJson(json);
    }

    private dev.langchain4j.data.message.ChatMessage nativeMessage(
            com.shiyu.ai.model.contract.model.ChatMessage message) {
        String role = message.role().toUpperCase(java.util.Locale.ROOT);
        String text =
                message.content().stream()
                        .map(ChatMessage.ContentPart::text)
                        .filter(Objects::nonNull)
                        .reduce("", String::concat);
        if ("SYSTEM".equals(role)) return SystemMessage.from(text);
        if ("TOOL".equals(role)) {
            ChatMessage.ContentPart result =
                    message.content().isEmpty() ? null : message.content().get(0);
            String id =
                    result == null || result.toolCallId() == null ? "tool" : result.toolCallId();
            String name = result == null || result.toolName() == null ? "tool" : result.toolName();
            return ToolExecutionResultMessage.from(id, name, text);
        }
        if ("ASSISTANT".equals(role)) {
            List<ToolExecutionRequest> calls =
                    message.content().stream()
                            .filter(p -> "tool_call".equalsIgnoreCase(p.type()))
                            .map(
                                    p ->
                                            ToolExecutionRequest.builder()
                                                    .id(p.toolCallId())
                                                    .name(p.toolName())
                                                    .arguments(
                                                            Objects.toString(
                                                                    p.toolArguments(),
                                                                    Objects.toString(
                                                                            p.text(), "{}")))
                                                    .build())
                            .toList();
            return calls.isEmpty() ? AiMessage.from(text) : AiMessage.from(text, calls);
        }
        List<Content> contents = new ArrayList<>();
        for (ChatMessage.ContentPart part : message.content()) {
            if ("image".equalsIgnoreCase(part.type()) && part.uri() != null)
                contents.add(ImageContent.from(part.uri()));
            else if ("audio".equalsIgnoreCase(part.type()) && part.uri() != null)
                contents.add(AudioContent.from(part.uri()));
            else if ("file".equalsIgnoreCase(part.type()))
                throw new IllegalArgumentException(
                        "configured provider does not support file content parts");
            else if (part.text() != null) contents.add(TextContent.from(part.text()));
        }
        return UserMessage.from(contents.isEmpty() ? List.of(TextContent.from(text)) : contents);
    }

    private String validate(ChatRequest request) {
        if (request == null || request.getPlatform() == null || request.getPlatform().isBlank())
            return "platform is required";
        if (request.getMessages() == null || request.getMessages().isEmpty())
            return "messages cannot be empty";
        for (ChatMessage message : request.getMessages()) {
            if (message == null || message.role() == null || message.role().isBlank())
                return "message role is required";
            for (ChatMessage.ContentPart part : message.content()) {
                if (part == null || part.type() == null || part.type().isBlank())
                    return "content part type is required";
                String type = part.type().toLowerCase(java.util.Locale.ROOT);
                if (!java.util.Set.of(
                                "text",
                                "reasoning",
                                "image",
                                "audio",
                                "file",
                                "tool_call",
                                "tool_result")
                        .contains(type)) {
                    return "unsupported content part type: " + type;
                }
            }
        }
        if (request.getTenantId() <= 0) return "tenantId is required";
        return null;
    }

    /** 预检失败的流式 FAILED 事件：错误码、平台与可展示原因齐全，供前端直接呈现。 */
    private ChatResponse failedEvent(ChatRequest resolved, PlatformUnavailableException ex) {
        return ChatResponse.builder()
                .success(false)
                .eventType("FAILED")
                .errorMessage(ex.getMessage())
                .errorCode(ex.getErrorCode().code())
                .platform(resolved.getPlatform())
                .model(resolved.getModel())
                .build();
    }

    /** 在异常链（含 suppressed）中查找预检快速失败异常，找到则原样保留其文案与错误码。 */
    private static PlatformUnavailableException findUnavailable(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof PlatformUnavailableException unavailable) return unavailable;
            for (Throwable suppressed : current.getSuppressed()) {
                if (suppressed instanceof PlatformUnavailableException unavailable) {
                    return unavailable;
                }
            }
            if (current.getCause() == current) break;
        }
        return null;
    }

    private ChatResponse error(String message, ChatRequest request, ChatErrorCode errorCode) {
        return ChatResponse.builder()
                .success(false)
                .eventType("FAILED")
                .errorMessage(message)
                .errorCode(errorCode.code())
                .platform(request == null ? null : request.getPlatform())
                .model(request == null ? null : request.getModel())
                .build();
    }

    private void publishUsage(ChatRequest request, String model, TokenUsage usage, long started) {
        eventPublisher.publishEvent(
                new ModelCallEvent(
                        request.getPlatform(),
                        model,
                        input(usage),
                        output(usage),
                        System.currentTimeMillis() - started,
                        request.getGenerationRunId(),
                        eventTenant(request),
                        eventUser(request)));
    }

    private void publishUsageValues(ChatRequest request, ChatResponse response, long started) {
        if (response == null) return;
        eventPublisher.publishEvent(
                new ModelCallEvent(
                        request.getPlatform(),
                        response.getModel() == null ? request.getModel() : response.getModel(),
                        response.getPromptTokens() == null ? 0 : response.getPromptTokens(),
                        response.getCompletionTokens() == null ? 0 : response.getCompletionTokens(),
                        System.currentTimeMillis() - started,
                        request.getGenerationRunId(),
                        eventTenant(request),
                        eventUser(request)));
    }

    private TenantId routeTenant(ChatRequest request) {
        if (request == null || request.getTenantId() <= 0) return null;
        return new TenantId(request.getTenantId());
    }

    private TenantId eventTenant(ChatRequest request) {
        return request == null || request.getTenantId() <= 0
                ? null
                : new TenantId(request.getTenantId());
    }

    private UserId eventUser(ChatRequest request) {
        return request == null || request.getUserId() <= 0 ? null : new UserId(request.getUserId());
    }

    private int input(TokenUsage usage) {
        return usage == null || usage.inputTokenCount() == null ? 0 : usage.inputTokenCount();
    }

    private int output(TokenUsage usage) {
        return usage == null || usage.outputTokenCount() == null ? 0 : usage.outputTokenCount();
    }

    private int total(TokenUsage usage) {
        return usage == null || usage.totalTokenCount() == null
                ? input(usage) + output(usage)
                : usage.totalTokenCount();
    }

    private int estimateInput(ChatRequest request) {
        return Math.max(
                1,
                request.getMessages().stream()
                        .mapToInt(
                                m ->
                                        estimate(
                                                m.content().stream()
                                                        .map(ChatMessage.ContentPart::text)
                                                        .filter(Objects::nonNull)
                                                        .reduce("", String::concat)))
                        .sum());
    }

    private int estimate(String value) {
        return Math.max(1, TokenEstimator.estimateTokens(value));
    }
}
