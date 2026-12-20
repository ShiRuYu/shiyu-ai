package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.conversation.implementation.application.ConversationService;
import com.shiyu.ai.conversation.implementation.application.PromptAssembler;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.web.adapter.OpenAiProtocolAdapter;
import com.shiyu.ai.conversation.implementation.web.adapter.OpenAiProtocolAdapter.ChatCompletionRequest;
import com.shiyu.ai.conversation.implementation.web.adapter.OpenAiProtocolAdapter.ResponsesRequest;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatMessage;
import com.shiyu.ai.model.contract.model.ChatRequest;
import com.shiyu.ai.model.contract.model.ChatErrorCode;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.extern.slf4j.Slf4j;

import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 提供 OpenAI 兼容的模型列表、Chat Completions 和 Responses 端点，并编排模型调用、运行时记录与会话持久化。
 */
@Slf4j
@RestController
@RequestMapping("/api")
public class OpenAiCompatibleController {
    /** 执行内部聊天模型调用的引擎。 */
    private final ChatEngine chatEngine;

    /** 翻译 OpenAI 协议请求、响应和流事件的适配器。 */
    private final OpenAiProtocolAdapter adapter;

    /** 创建会话、追加消息并记录完成生成的会话服务。 */
    private final ConversationService conversationService;

    /** 查询既有会话及其消息路径的仓储。 */
    private final ConversationRepository conversationRepository;

    /** 记录本次 API 调用的运行时状态和事件。 */
    private final AiRuntimePort runtime;

    /**
     * 注入模型引擎、协议适配器、会话协作组件和运行时端口。
     */
    public OpenAiCompatibleController(
            ChatEngine chatEngine,
            OpenAiProtocolAdapter adapter,
            ConversationService conversationService,
            ConversationRepository conversationRepository,
            AiRuntimePort runtime) {
        this.chatEngine = chatEngine;
        this.adapter = adapter;
        this.conversationService = conversationService;
        this.conversationRepository = conversationRepository;
        this.runtime = runtime;
    }

    /**
     * 返回当前可用模型的 OpenAI 模型列表。
     */
    @GetMapping("/model/models")
    public Map<String, Object> models() {
        return adapter.models();
    }

    /**
     * 处理 Chat Completions 请求，按 stream 字段返回 JSON 响应或 SSE 流。
     */
    @PostMapping(
            value = "/conversation/chat/completions",
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_EVENT_STREAM_VALUE})
    public Object chatCompletions(@RequestBody ChatCompletionRequest request) {
        List<ChatMessage> messages = adapter.messages(request);
        String provider = adapter.platform(request.model(), request.platform());
        ChatRequest modelRequest =
                adapter.chatRequest(
                        request,
                        messages,
                        provider,
                        ActorContextHttpAdapter.tenantId(),
                        ActorContextHttpAdapter.userId());
        AiRun run = beginRun(request.model(), messages, request.conversationId());
        boolean store = adapter.shouldStore(request.store(), request.conversationId());
        if (Boolean.TRUE.equals(request.stream()))
            return stream(
                    modelRequest,
                    request.model(),
                    provider,
                    "chat.completion",
                    store,
                    request.conversationId(),
                    messages,
                    run);
        if (run != null) runtime.append(run, AiRunEventType.MODEL_STARTED, "{}", true);
        ChatResponse response;
        try {
            response = chatEngine.chat(modelRequest);
        } catch (RuntimeException ex) {
            failRun(run, ex);
            throw ex;
        }
        requireSuccessful(response, run);
        boolean persisted =
                persistIfRequested(
                        store,
                        request.conversationId(),
                        messages,
                        response.getContent(),
                        provider,
                        request.model(),
                        run);
        if (!persisted) completeRun(run, response);
        return adapter.completion(request.model(), response);
    }

    /**
     * 处理 Responses 请求，按 stream 字段返回 JSON 响应或 SSE 流。
     */
    @PostMapping(
            value = "/conversation/responses",
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_EVENT_STREAM_VALUE})
    public Object responses(@RequestBody ResponsesRequest request) {
        List<ChatMessage> messages = adapter.messages(request);
        String provider = adapter.platform(request.model(), request.platform());
        ChatRequest modelRequest =
                adapter.chatRequest(
                        request,
                        messages,
                        provider,
                        ActorContextHttpAdapter.tenantId(),
                        ActorContextHttpAdapter.userId());
        AiRun run = beginRun(request.model(), messages, request.conversationId());
        boolean store = adapter.shouldStore(request.store(), request.conversationId());
        if (Boolean.TRUE.equals(request.stream()))
            return stream(
                    modelRequest,
                    request.model(),
                    provider,
                    "response.output_text.delta",
                    store,
                    request.conversationId(),
                    messages,
                    run);
        if (run != null) runtime.append(run, AiRunEventType.MODEL_STARTED, "{}", true);
        ChatResponse response;
        try {
            response = chatEngine.chat(modelRequest);
        } catch (RuntimeException ex) {
            failRun(run, ex);
            throw ex;
        }
        requireSuccessful(response, run);
        boolean persisted =
                persistIfRequested(
                        store,
                        request.conversationId(),
                        messages,
                        response.getContent(),
                        provider,
                        request.model(),
                        run);
        if (!persisted) completeRun(run, response);
        return adapter.response(request.model(), response);
    }

    /**
     * 启动模型流，逐块记录运行时事件并翻译为 SSE，结束时按终态持久化或收尾运行时。
     */
    private Flux<ServerSentEvent<String>> stream(
            ChatRequest request,
            String model,
            String provider,
            String event,
            Boolean store,
            String conversationId,
            List<ChatMessage> storeMessages,
            AiRun run) {
        OpenAiProtocolAdapter.StreamTranslator translator = adapter.streamTranslator(event, model);
        if (run != null) runtime.append(run, AiRunEventType.MODEL_STARTED, "{}", true);
        Flux<ServerSentEvent<String>> chunks =
                chatEngine
                        .stream(request)
                        .map(
                                chunk -> {
                                    String type = translator.eventType(chunk);
                                    appendRuntimeEvent(run, chunk, type);
                                    return translator.translate(chunk, type);
                                });
        return chunks.concatWith(Flux.just(translator.done()))
                .doOnComplete(
                        () ->
                                TenantScope.withTenant(
                                        new TenantId(request.getTenantId()),
                                        () -> {
                                            if ("COMPLETED".equals(translator.terminalType())) {
                                                boolean persisted =
                                                        persistIfRequested(
                                                                store,
                                                                conversationId,
                                                                storeMessages,
                                                                translator.answer(),
                                                                provider,
                                                                model,
                                                                run);
                                                if (!persisted) completeRun(run, null);
                                            } else if ("CANCELLED".equals(
                                                    translator.terminalType())) {
                                                cancelRun(run);
                                            } else {
                                                failRun(
                                                        run,
                                                        new IllegalStateException(
                                                                "model stream ended without completion"));
                                            }
                                            return null;
                                        }))
                .doOnError(
                        error ->
                                TenantScope.withTenant(
                                        new TenantId(request.getTenantId()),
                                        () -> {
                                            failRun(run, error);
                                            return null;
                                        }));
    }

    /**
     * 为本次 OpenAI 兼容调用创建运行时记录，并保存已翻译消息的 JSON。
     */
    private AiRun beginRun(String model, List<ChatMessage> messages, String conversationId) {
        long tenant = ActorContextHttpAdapter.tenantId();
        long owner = ActorContextHttpAdapter.userId();
        return runtime.startRun(
                new AiRunContext(
                        new TenantId(tenant),
                        owner,
                        null,
                        null,
                        conversationId,
                        null,
                        null,
                        null,
                        Map.of()),
                AiRunSource.API,
                "openai",
                model,
                JSONUtils.toJsonString(messages));
    }

    /**
     * 把内部流式块映射为运行时事件；用量、工具调用和推理增量分别记录。
     */
    private void appendRuntimeEvent(AiRun run, ChatResponse chunk, String type) {
        if (run == null) return;
        TenantScope.withTenant(run.tenantId(), () -> {
            appendRuntimeEventInTenant(run, chunk, type);
            return null;
        });
    }

    private void appendRuntimeEventInTenant(AiRun run, ChatResponse chunk, String type) {
        if ("USAGE".equals(type)) {
            int prompt = chunk.getPromptTokens() == null ? 0 : chunk.getPromptTokens();
            int completion = chunk.getCompletionTokens() == null ? 0 : chunk.getCompletionTokens();
            runtime.recordUsage(
                    run.id(),
                    run.tenantId(),
                    run.ownerUserId().value(),
                    prompt,
                    completion,
                    chunk.isEstimatedUsage(),
                    null);
            runtime.append(
                    run,
                    AiRunEventType.MODEL_USAGE,
                    JSONUtils.toJsonString(
                            Map.of(
                                    "promptTokens",
                                    prompt,
                                    "completionTokens",
                                    completion,
                                    "estimated",
                                    chunk.isEstimatedUsage())),
                    true);
        } else if ("TOOL_CALL".equals(type))
            runtime.append(
                    run,
                    AiRunEventType.MODEL_TOOL_CALL_DELTA,
                    JSONUtils.toJsonString(
                            Map.of(
                                    "id",
                                    Optional.ofNullable(chunk.getToolCallId()).orElse(""),
                                    "name",
                                    Optional.ofNullable(chunk.getToolName()).orElse("tool"))),
                    true);
        else if ("REASONING_DELTA".equals(type))
            runtime.append(run, AiRunEventType.MODEL_REASONING_DELTA, "{}", true);
        else if ("BLOCK_STARTED".equals(type))
            runtime.append(run, AiRunEventType.MODEL_BLOCK_STARTED, "{}", true);
        else if ("BLOCK_COMPLETED".equals(type))
            runtime.append(run, AiRunEventType.MODEL_BLOCK_COMPLETED, "{}", true);
        else if (!"COMPLETED".equals(type))
            runtime.append(run, AiRunEventType.MODEL_DELTA, "{}", true);
    }

    /**
     * 记录非持久化调用的用量并把运行时标记为完成；流式完成时可不带最终响应。
     */
    private void completeRun(AiRun run, ChatResponse response) {
        if (run == null) return;
        if (response != null) {
            int prompt = response.getPromptTokens() == null ? 0 : response.getPromptTokens();
            int completion =
                    response.getCompletionTokens() == null
                            ? adapter.estimate(response.getContent())
                            : response.getCompletionTokens();
            runtime.recordUsage(
                    run.id(),
                    run.tenantId(),
                    run.ownerUserId().value(),
                    prompt,
                    completion,
                    response.isEstimatedUsage(),
                    null);
        }
        runtime.finish(
                run.id(), run.tenantId(), run.ownerUserId().value(), AiRunStatus.COMPLETED, null);
    }

    /**
     * 校验模型响应成功；失败时先收尾运行时，再以统一公开信息返回网关错误。
     */
    private void requireSuccessful(ChatResponse response, AiRun run) {
        if (response != null && response.isSuccess()) return;
        String failureMessage = adapter.failureMessage(response);
        String errorCode =
                ChatErrorCode.normalize(
                        response == null ? null : response.getErrorCode(), failureMessage);
        log.error(
                "model call failed runId={} errorCode={} errorMessage={} providerRequestId={}",
                run == null ? null : run.id(),
                errorCode,
                failureMessage,
                response == null ? null : response.getProviderRequestId());
        if (run != null) {
            runtime.finish(
                    run.id(), run.tenantId(), run.ownerUserId().value(), AiRunStatus.FAILED, errorCode);
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_GATEWAY,
                OpenAiProtocolAdapter.PUBLIC_MODEL_FAILURE,
                new IllegalStateException(failureMessage));
    }

    /**
     * 把运行时标记为失败，errorCode 存稳定错误分类，message 只进日志不落码列。
     */
    private void failRun(AiRun run, Throwable error) {
        if (run == null) return;
        String errorCode =
                error == null ? ChatErrorCode.INTERNAL_ERROR.code() : ChatErrorCode.classify(error).code();
        log.error(
                "model run failed runId={} errorCode={} errorMessage={}",
                run.id(),
                errorCode,
                error == null ? null : error.getMessage(),
                error);
        runtime.finish(
                run.id(), run.tenantId(), run.ownerUserId().value(), AiRunStatus.FAILED, errorCode);
    }

    /**
     * 把运行时标记为取消，并记录模型取消原因。
     */
    private void cancelRun(AiRun run) {
        if (run == null) return;
        runtime.finish(
                run.id(),
                run.tenantId(),
                run.ownerUserId().value(),
                AiRunStatus.CANCELLED,
                "MODEL_CANCELLED");
    }

    /**
     * 按 store 要求创建或复用会话，补齐未保存的输入消息并记录助手回答的完成生成。
     */
    private boolean persistIfRequested(
            Boolean store,
            String conversationId,
            List<ChatMessage> messages,
            String answer,
            String provider,
            String model,
            AiRun runtimeRun) {
        if (!Boolean.TRUE.equals(store)) return false;
        long tenant = ActorContextHttpAdapter.tenantId();
        long owner = ActorContextHttpAdapter.userId();
        var conversation =
                adapter.hasText(conversationId)
                        ? conversationRepository
                                .findConversation(conversationId, new TenantId(tenant), owner)
                                .orElseThrow(
                                        () ->
                                                new org.springframework.web.server
                                                        .ResponseStatusException(
                                                        org.springframework.http.HttpStatus
                                                                .NOT_FOUND,
                                                        "conversation not found"))
                        : conversationService.create(
                                new TenantId(tenant),
                                owner,
                                provider,
                                provider + " API",
                                provider,
                                model,
                                null);
        List<ConversationMessage> existingPath =
                PromptAssembler.activePath(
                        conversationRepository
                                .listMessages(conversation.id(), new TenantId(tenant), owner, 1000)
                                .reversed(),
                        conversation.activeLeafMessageId(),
                        1000);
        int existingCursor = 0;
        ConversationMessage lastUser = null;
        for (ChatMessage message : messages) {
            var current =
                    conversationRepository
                            .findConversation(conversation.id(), new TenantId(tenant), owner)
                            .orElse(conversation);
            MessageRole role;
            try {
                role = MessageRole.valueOf(message.role().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                log.warn(
                        "消息角色无法识别，降级为 USER: conversationId={}, role={}",
                        conversation.id(),
                        message.role() == null || message.role().length() <= 64
                                ? message.role()
                                : message.role().substring(0, 64));
                role = MessageRole.USER;
            }
            String text =
                    message.content().stream()
                            .map(ChatMessage.ContentPart::text)
                            .filter(Objects::nonNull)
                            .reduce("", String::concat);
            if (existingCursor < existingPath.size()
                    && sameMessage(existingPath.get(existingCursor), role, text)) {
                if (role == MessageRole.USER) lastUser = existingPath.get(existingCursor);
                existingCursor++;
                continue;
            }
            var saved =
                    conversationService.appendMessage(
                            current, current.activeLeafMessageId(), role, text, null, null);
            if (role == MessageRole.USER) lastUser = saved;
        }
        if (lastUser != null) {
            int promptTokens =
                    messages.stream()
                            .mapToInt(
                                    message ->
                                            adapter.estimate(
                                                    message.content().stream()
                                                            .map(ChatMessage.ContentPart::text)
                                                            .filter(Objects::nonNull)
                                                            .reduce("", String::concat)))
                            .sum();
            int completionTokens = adapter.estimate(answer);
            conversationService.recordCompletedGeneration(
                    conversation,
                    lastUser,
                    answer,
                    provider,
                    model,
                    promptTokens,
                    completionTokens,
                    runtime,
                    runtimeRun);
            return true;
        }
        return false;
    }

    /**
     * 判断既有会话消息与待保存消息的角色和文本是否相同。
     */
    private boolean sameMessage(ConversationMessage existing, MessageRole role, String text) {
        return existing.role() == role && Objects.equals(existing.textContent(), text);
    }
}
