package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.application.ConversationService;
import com.shiyu.ai.conversation.implementation.application.GenerationRunner;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.IdempotencyRepository;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.validation.Valid;

import lombok.Data;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * 消息 REST 接口（/api/conversation/messages）：编辑消息（生成新版本节点）与对
 * 用户消息重新生成。所有操作按当前登录租户与用户隔离，均支持 Idempotency-Key
 * 幂等回放。
 */
@RestController
@RequestMapping("/api/conversation/messages")
public class MessageController {
    /** 会话应用服务，负责追加编辑版本与创建生成。 */
    private final ConversationService conversations;
    /** 会话仓储，用于查询消息与会话、切换活跃叶。 */
    private final ConversationRepository repository;
    /** 生成仓储，用于幂等回放时查询已创建的生成。 */
    private final GenerationRepository generations;
    /** 生成运行器，负责启动生成与准入处理。 */
    private final GenerationRunner runner;
    /** 幂等仓储，用于编辑与重新生成的幂等校验与回放。 */
    private final IdempotencyRepository idempotency;

    /**
     * 组装消息控制器所需的协作方。
     *
     * @param conversations 会话应用服务
     * @param repository 会话仓储
     * @param generations 生成仓储
     * @param runner 生成运行器
     * @param idempotency 幂等仓储
     */
    public MessageController(
            ConversationService conversations,
            ConversationRepository repository,
            GenerationRepository generations,
            GenerationRunner runner,
            IdempotencyRepository idempotency) {
        this.conversations = conversations;
        this.repository = repository;
        this.generations = generations;
        this.runner = runner;
        this.idempotency = idempotency;
    }

    /**
     * 编辑消息：不改原消息，而是在其父节点下追加同角色的新版本（来源指向原消息）
     * 并推进活跃叶；内容为空返回 422，消息或会话不存在返回 404。带 Idempotency-Key
     * 时同键同内容回放已编辑消息，同键不同内容返回 409。
     *
     * @param messageId 被编辑的消息标识
     * @param idempotencyKey 幂等键请求头，可为空表示不做幂等
     * @param request 新消息内容，必填
     * @return 编辑产生的新消息
     */
    @PostMapping("/{messageId}/edits")
    public Result<ConversationMessage> edit(
            @PathVariable String messageId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody EditRequest request) {
        String operation = "message.edit:" + messageId;
        if (request == null || request.content == null || request.content.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_CONTENT, "message content is required");
        }
        TenantId tenantId = tenant();
        long ownerUserId = user();
        String fingerprint = IdempotencyRepository.fingerprint(request.content);
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            var existingId = idempotency.find(tenantId, ownerUserId, operation, idempotencyKey);
            if (existingId.isPresent()) {
                requireMatchingFingerprint(operation, idempotencyKey, fingerprint);
                return Result.success(
                        repository.findMessage(existingId.get(), tenantId, ownerUserId)
                                .orElseThrow(() -> new IllegalStateException("idempotent message not found")));
            }
        }
        ConversationMessage original =
                repository
                        .findMessage(messageId, tenantId, ownerUserId)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "message not found"));
        Conversation conversation =
                repository
                        .findConversation(original.conversationId(), tenantId, ownerUserId)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "conversation not found"));
        try {
            ConversationMessage edited =
                    idempotencyKey == null || idempotencyKey.isBlank()
                            ? conversations.appendMessage(
                                    conversation, original.parentMessageId(), original.role(),
                                    request.content, null, null, original.id())
                            : conversations.appendMessageIdempotent(
                                    conversation, original.parentMessageId(), original.role(),
                                    request.content, original.id(), idempotency, operation,
                                    idempotencyKey, fingerprint, Ids.hyphenated());
            return Result.success(edited);
        } catch (IllegalStateException conflict) {
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                var existingId = idempotency.find(tenantId, ownerUserId, operation, idempotencyKey);
                if (existingId.isPresent()) {
                    requireMatchingFingerprint(operation, idempotencyKey, fingerprint);
                    return Result.success(
                            repository.findMessage(existingId.get(), tenantId, ownerUserId)
                                    .orElseThrow(() -> new IllegalStateException("idempotent message not found")));
                }
            }
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.CONFLICT, conflict.getMessage(), conflict);
        }
    }

    /**
     * 对一条用户消息重新生成：活跃叶不在该消息时先切换过去，创建生成并启动；
     * 非用户消息返回 422。准入拒绝时回滚生成记录与活跃叶并返回 429。带
     * Idempotency-Key 时同键同平台/模型回放已创建生成（仍在准入中返回 409 提示重试）。
     *
     * @param messageId 作为生成输入的用户消息标识
     * @param idempotencyKey 幂等键请求头，可为空表示不做幂等
     * @param request 可选的平台/模型覆盖，可为空
     * @return 已启动（或幂等回放）的生成运行记录
     */
    @PostMapping("/{messageId}/generations")
    public Result<GenerationRun> retry(
            @PathVariable String messageId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) RetryRequest request) {
        TenantId tenant = tenant();
        long user = user();
        String operation = "message.generation:" + messageId;
        String platform = request == null ? null : request.platform;
        String model = request == null ? null : request.model;
        String fingerprint = IdempotencyRepository.fingerprint(platform, model);
        boolean keyed = idempotencyKey != null && !idempotencyKey.isBlank();
        if (keyed) {
            var existingId = idempotency.find(tenant, user, operation, idempotencyKey);
            if (existingId.isPresent()) {
                requireMatchingFingerprint(operation, idempotencyKey, fingerprint);
                return Result.success(requireReplayableGeneration(existingId.get(), tenant, user));
            }
        }
        ConversationMessage input =
                repository
                        .findMessage(messageId, tenant, user)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "message not found"));
        if (input.role() != MessageRole.USER) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_CONTENT, "only user messages can be generated");
        }
        Conversation conversation =
                repository
                        .findConversation(input.conversationId(), tenant, user)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                HttpStatus.NOT_FOUND, "conversation not found"));
        String previousLeaf = conversation.activeLeafMessageId();
        boolean moveLeaf = !messageId.equals(previousLeaf);
        GenerationRun run;
        try {
            if (keyed) {
                run = conversations.createGenerationIdempotent(
                        conversation, input, platform, model, operation, idempotencyKey,
                        fingerprint, Ids.hyphenated(), moveLeaf);
            } else {
                if (moveLeaf) {
                    Conversation active = new Conversation(
                            conversation.id(), conversation.tenantId(), conversation.ownerUserId(),
                            conversation.sceneType(), conversation.title(), conversation.status(),
                            conversation.parentConversationId(), conversation.branchFromMessageId(),
                            input.id(), conversation.rollingSummary(), conversation.platform(),
                            conversation.model(), conversation.version() + 1,
                            conversation.createdAt(), java.time.Instant.now());
                    if (repository.updateConversation(active, conversation.version()) != 1) {
                        throw new IllegalStateException("conversation was modified");
                    }
                    conversation = active;
                }
                run = conversations.createGeneration(conversation, input, platform, model);
            }
        } catch (IllegalStateException conflict) {
            if (keyed) return replayOrConflict(operation, idempotencyKey, fingerprint);
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.CONFLICT, conflict.getMessage(), conflict);
        }
        try {
            runner.start(run, tenant, user);
        } catch (
                com.shiyu.ai.conversation.implementation.application.GenerationAdmissionException
                        denied) {
            conversations.rollbackRejectedGeneration(
                    run, tenant, user, false, moveLeaf, previousLeaf, operation,
                    keyed ? idempotencyKey : null);
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS, denied.errorCode(), denied);
        }
        return Result.success(run);
    }

    private GenerationRun requireReplayableGeneration(
            String generationId, TenantId tenantId, long ownerUserId) {
        GenerationRun generation =
                generations
                        .find(generationId, tenantId, ownerUserId)
                        .orElseThrow(
                                () ->
                                        new org.springframework.web.server.ResponseStatusException(
                                                HttpStatus.CONFLICT,
                                                "generation admission was rolled back; retry the request"));
        if (generation.status() == GenerationStatus.CREATED) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.CONFLICT, "generation admission is still in progress; retry the request");
        }
        return generation;
    }

    private void requireMatchingFingerprint(
            String operation, String key, String fingerprint) {
        if (!idempotency.findFingerprint(tenant(), user(), operation, key)
                .filter(fingerprint::equals)
                .isPresent()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.CONFLICT, "idempotency key was used for a different request");
        }
    }

    private Result<GenerationRun> replayOrConflict(
            String operation, String key, String fingerprint) {
        var existingId = idempotency.find(tenant(), user(), operation, key);
        if (existingId.isPresent()) {
            requireMatchingFingerprint(operation, key, fingerprint);
            return Result.success(requireReplayableGeneration(existingId.get(), tenant(), user()));
        }
        throw new org.springframework.web.server.ResponseStatusException(
                HttpStatus.CONFLICT, "idempotency key is already in use");
    }

    private TenantId tenant() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    private long user() {
        return ActorContextHttpAdapter.userId();
    }

    /** 编辑消息请求：新消息内容，必填。 */
    @Data
    public static class EditRequest {
        private String content;
    }

    /** 重新生成请求：可选的平台/模型覆盖。 */
    @Data
    public static class RetryRequest {
        private String platform;
        /** 模型覆盖，可为空表示用会话默认。 */
        private String model;
    }
}
