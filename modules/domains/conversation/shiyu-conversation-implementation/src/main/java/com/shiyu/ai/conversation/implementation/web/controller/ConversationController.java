package com.shiyu.ai.conversation.implementation.web.controller;

import com.shiyu.ai.conversation.implementation.domain.chat.codec.ConversationExchangeCodec;

import com.shiyu.ai.agent.contract.runtime.ContextItem;
import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.implementation.application.ConversationMessageService;
import com.shiyu.ai.conversation.implementation.application.ConversationPromptService;
import com.shiyu.ai.conversation.implementation.application.ConversationRequestException;
import com.shiyu.ai.conversation.implementation.application.ConversationService;
import com.shiyu.ai.conversation.implementation.application.PromptSafety;
import com.shiyu.ai.conversation.implementation.domain.model.*;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.IdempotencyRepository;
import com.shiyu.ai.conversation.implementation.web.support.imports.ConversationImportPreviewStore;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.contract.model.ChatMessage;

import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 会话 REST 接口（/api/conversation/conversations）：会话 CRUD、消息列表与发送、
 * 活跃叶切换、提示词预览、分支、导出与两阶段导入。
 *
 * <p>所有操作按当前登录租户与用户隔离，他人会话一律按不存在处理；创建支持
 * Idempotency-Key 幂等回放。
 */
@Slf4j
@Tag(name = "Conversation Platform")
@RestController
@RequestMapping("/api/conversation/conversations")
public class ConversationController {
    /** 会话应用服务，负责创建、分支与导入追加。 */
    private final ConversationService conversations;
    /** 会话仓储，用于查询与更新会话及消息。 */
    private final ConversationRepository conversationRepository;
    /** 消息发送编排服务，承接幂等校验、生成创建与准入拒绝回滚。 */
    private final ConversationMessageService messageService;
    /** 幂等仓储，用于会话创建的幂等校验与回放。 */
    private final IdempotencyRepository idempotency;
    /** 导入预览存储，用于校验并消费导入预览令牌。 */
    private final ConversationImportPreviewStore importPreviews;
    /** 提示词组装服务，用于提示词预览。 */
    private final ConversationPromptService promptService;

    /**
     * 组装会话控制器所需的协作方；消息发送编排已下沉到应用层服务。
     *
     * @param conversations 会话应用服务，负责创建、分支与导入追加
     * @param conversationRepository 会话仓储，用于查询与更新会话及消息
     * @param messageService 消息发送编排服务，承接幂等与准入回滚
     * @param idempotency 幂等仓储，用于会话创建的幂等校验与回放
     * @param importPreviews 导入预览存储，用于校验并消费导入预览令牌
     * @param promptService 提示词组装服务，用于提示词预览
     */
    public ConversationController(
            ConversationService conversations,
            ConversationRepository conversationRepository,
            ConversationMessageService messageService,
            IdempotencyRepository idempotency,
            ConversationImportPreviewStore importPreviews,
            ConversationPromptService promptService) {
        this.conversations = conversations;
        this.conversationRepository = conversationRepository;
        this.messageService = messageService;
        this.idempotency = idempotency;
        this.importPreviews = importPreviews;
        this.promptService = promptService;
    }

    /**
     * 创建会话；带 Idempotency-Key 时按请求指纹幂等：同键同指纹回放已创建会话，
     * 同键不同指纹返回 409，并发冲突时再尝试回放。
     *
     * @param idempotencyKey 幂等键请求头，可为空表示不做幂等
     * @param request 场景、标题、平台/模型与可选 systemPrompt
     * @return 新创建或幂等回放的会话
     */
    @PostMapping
    public Result<Conversation> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateConversationRequest request) {
        long userId = currentUser();
        String operation = "conversation.create";
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            return Result.success(
                    conversations.create(
                            currentTenant(),
                            userId,
                            request.sceneType,
                            request.title,
                            request.platform,
                            request.model,
                            request.systemPrompt));
        }
        String fingerprint =
                IdempotencyRepository.fingerprint(
                        request.sceneType,
                        request.title,
                        request.platform,
                        request.model,
                        request.systemPrompt);
        var existingId = idempotency.find(currentTenant(), userId, operation, idempotencyKey);
        if (existingId.isPresent()) {
            requireMatchingFingerprint(currentTenant(), userId, operation, idempotencyKey, fingerprint);
            return Result.success(
                    conversationRepository
                            .findConversation(existingId.get(), currentTenant(), userId)
                            .orElseThrow(() -> new IllegalStateException("idempotent conversation not found")));
        }
        try {
            return Result.success(
                    conversations.createIdempotent(
                            currentTenant(), userId, request.sceneType, request.title,
                            request.platform, request.model, request.systemPrompt, operation,
                            idempotencyKey, fingerprint, java.util.UUID.randomUUID().toString()));
        } catch (IllegalStateException conflict) {
            return replayOrConflict(operation, idempotencyKey, fingerprint);
        }
    }

    /**
     * 分页列出当前用户的会话。
     *
     * @param limit 每页条数，默认 20
     * @param offset 跳过条数，默认 0
     * @return 当前页会话列表
     */
    @GetMapping
    public Result<List<Conversation>> list(
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return Result.success(
                conversationRepository.listConversations(
                        currentTenant(), currentUser(), limit, offset));
    }

    /**
     * 查询会话详情，不存在或不属于当前用户时抛错。
     *
     * @param id 会话标识
     * @return 会话详情
     */
    @GetMapping("/{id}")
    public Result<Conversation> detail(@PathVariable String id) {
        return Result.success(
                conversationRepository
                        .findConversation(id, currentTenant(), currentUser())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found")));
    }

    /**
     * 列出会话消息（时间正序，含各分支）；先校验会话归属。
     *
     * @param id 会话标识
     * @param limit 最多返回条数，默认 1000
     * @return 消息列表
     */
    @GetMapping("/{id}/messages")
    public Result<List<ConversationMessage>> messages(
            @PathVariable String id, @RequestParam(defaultValue = "1000") int limit) {
        conversationRepository
                .findConversation(id, currentTenant(), currentUser())
                .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        return Result.success(
                conversationRepository
                        .listMessages(id, currentTenant(), currentUser(), limit)
                        .reversed());
    }

    /**
     * 部分更新会话标题与状态（未传字段保持原值，状态按枚举名解析）；版本乐观锁
     * 失败返回 409。
     *
     * @param id 会话标识
     * @param request 可选的新标题与新状态
     * @return 更新后的会话
     */
    @PatchMapping("/{id}")
    public Result<Conversation> update(
            @PathVariable String id, @RequestBody UpdateConversationRequest request) {
        Conversation current =
                conversationRepository
                        .findConversation(id, currentTenant(), currentUser())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        ConversationStatus status =
                request.status == null
                        ? current.status()
                        : ConversationStatus.valueOf(request.status.toUpperCase());
        Conversation next =
                new Conversation(
                        current.id(),
                        current.tenantId(),
                        current.ownerUserId(),
                        current.sceneType(),
                        request.title == null ? current.title() : request.title,
                        status,
                        current.parentConversationId(),
                        current.branchFromMessageId(),
                        current.activeLeafMessageId(),
                        current.rollingSummary(),
                        current.platform(),
                        current.model(),
                        current.version() + 1,
                        current.createdAt(),
                        java.time.Instant.now());
        if (conversationRepository.updateConversation(next, current.version()) != 1)
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT, "conversation was modified");
        return Result.success(next);
    }

    /**
     * 删除会话；不存在或不属于当前用户时抛错。
     *
     * @param id 会话标识
     * @return 空结果
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable String id) {
        if (conversationRepository.deleteConversation(id, currentTenant(), currentUser()) != 1)
            throw new IllegalArgumentException("conversation not found");
        return Result.success();
    }

    /**
     * 向会话发送一条用户消息并启动生成；幂等与准入回滚编排在应用层服务中完成。
     *
     * @param id 目标会话标识
     * @param idempotencyKey 幂等键请求头，可为空
     * @param request 消息内容与可选的平台/模型覆盖
     * @return 已启动（或幂等回放）的生成运行记录
     */
    @PostMapping("/{id}/messages")
    public Result<GenerationRun> message(
            @PathVariable String id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody MessageRequest request) {
        try {
            return Result.success(
                    messageService.sendMessage(
                            currentTenant(),
                            currentUser(),
                            id,
                            idempotencyKey,
                            request == null ? null : request.content,
                            request == null ? null : request.platform,
                            request == null ? null : request.model));
        } catch (ConversationRequestException rejected) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.valueOf(rejected.status()),
                    rejected.reason(),
                    rejected.getCause());
        }
    }

    /**
     * 在会话中创建一次生成，与发送消息同一条编排路径。
     *
     * @param id 目标会话标识
     * @param idempotencyKey 幂等键请求头，可为空
     * @param request 消息内容与可选的平台/模型覆盖
     * @return 已启动（或幂等回放）的生成运行记录
     */
    @PostMapping("/{id}/generations")
    public Result<GenerationRun> generation(
            @PathVariable String id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody MessageRequest request) {
        return message(id, idempotencyKey, request);
    }

    /**
     * 把会话活跃叶切换到指定消息（决定后续生成所沿的分支）；消息标识可走查询参数
     * 或请求体，消息不属于该会话返回 422。
     *
     * @param id 会话标识
     * @param messageId 目标活跃叶消息标识，可为空（改从请求体取）
     * @param body 含 messageId 的请求体，可为空
     * @return 空结果
     */
    @PostMapping("/{id}/active-leaf")
    public Result<Void> activeLeaf(
            @PathVariable String id,
            @RequestParam(required = false) String messageId,
            @RequestBody(required = false) ActiveLeafRequest body) {
        if (messageId == null && body != null) messageId = body.messageId;
        if (messageId == null || messageId.isBlank())
            throw new IllegalArgumentException("messageId is required");
        Conversation c =
                conversationRepository
                        .findConversation(id, currentTenant(), currentUser())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        conversationRepository
                .findMessage(messageId, currentTenant(), currentUser())
                .filter(m -> id.equals(m.conversationId()))
                .orElseThrow(
                        () ->
                                new org.springframework.web.server.ResponseStatusException(
                                        org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                                        "message does not belong to conversation"));
        conversationRepository.updateConversation(
                new Conversation(
                        c.id(),
                        c.tenantId(),
                        c.ownerUserId(),
                        c.sceneType(),
                        c.title(),
                        c.status(),
                        c.parentConversationId(),
                        c.branchFromMessageId(),
                        messageId,
                        c.rollingSummary(),
                        c.platform(),
                        c.model(),
                        c.version() + 1,
                        c.createdAt(),
                        java.time.Instant.now()),
                c.version());
        return Result.success();
    }

    /**
     * 预览下一次生成将发送的提示词：活跃路径消息、按来源拆分的片段（system、检索
     * 上下文、其余消息）及粗略 token 估算，并附模型消息 JSON 的 SHA-256 哈希。
     *
     * @param id 会话标识
     * @return 提示词预览（估算值为本地字符估算，非精确计量）
     */
    @GetMapping("/{id}/prompt-preview")
    public Result<PromptPreview> promptPreview(@PathVariable String id) {
        Conversation c =
                conversationRepository
                        .findConversation(id, currentTenant(), currentUser())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        ConversationPromptService.PromptAssembly assembly =
                promptService.assemble(
                        c,
                        conversationRepository
                                .listMessages(id, currentTenant(), currentUser(), 1000)
                                .reversed(),
                        currentTenant(),
                        currentUser());
        List<ConversationMessage> messages = assembly.conversationMessages();
        long estimated =
                assembly.modelMessages().stream()
                        .mapToLong(
                                m ->
                                        m.content().stream()
                                                .mapToLong(
                                                        p -> PromptSafety.estimateTokens(p.text()))
                                                .sum())
                        .sum();
        List<PromptSegment> segments = new java.util.ArrayList<>();
        messages.stream()
                .filter(m -> m.role() == MessageRole.SYSTEM)
                .forEach(
                        m ->
                                segments.add(
                                        new PromptSegment(
                                                m.role().name(),
                                                m.textContent(),
                                                PromptSafety.estimateTokens(m.textContent()))));
        for (ContextItem item : assembly.contextItems())
            segments.add(
                    new PromptSegment(
                            item.sourceType() + ":" + item.sourceId(),
                            item.content(),
                            PromptSafety.estimateTokens(item.content())));
        messages.stream()
                .filter(m -> m.role() != MessageRole.SYSTEM)
                .forEach(
                        m ->
                                segments.add(
                                        new PromptSegment(
                                                m.role().name(),
                                                m.textContent(),
                                                PromptSafety.estimateTokens(m.textContent()))));
        String canonicalPrompt = JSONUtils.toJsonString(assembly.modelMessages());
        return Result.success(
                new PromptPreview(
                        messages,
                        segments,
                        estimated,
                        false,
                        true,
                        "local-character-estimate",
                        java.util.Map.of("platform", c.platform(), "model", c.model()),
                        sha256(canonicalPrompt),
                        assembly.contextItems(),
                        assembly.contextTrace()));
    }

    /**
     * 从指定消息分叉出新会话；消息不属于该会话返回 422。
     *
     * @param id 源会话标识
     * @param messageId 分叉点消息标识
     * @return 新分支会话
     */
    @PostMapping("/{id}/branches")
    public Result<Conversation> branch(@PathVariable String id, @RequestParam String messageId) {
        Conversation source =
                conversationRepository
                        .findConversation(id, currentTenant(), currentUser())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        conversationRepository
                .findMessage(messageId, currentTenant(), currentUser())
                .filter(m -> id.equals(m.conversationId()))
                .orElseThrow(
                        () ->
                                new org.springframework.web.server.ResponseStatusException(
                                        org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                                        "message does not belong to conversation"));
        return Result.success(conversations.branch(source, messageId));
    }

    /**
     * 列出从该会话分叉出的子会话；先校验源会话归属。
     *
     * @param id 源会话标识
     * @return 分支会话列表
     */
    @GetMapping("/{id}/branches")
    public Result<List<Conversation>> branches(@PathVariable String id) {
        conversationRepository
                .findConversation(id, currentTenant(), currentUser())
                .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        return Result.success(
                conversationRepository.listBranches(id, currentTenant(), currentUser()));
    }

    /**
     * 导出会话消息（时间正序，至多 1000 条）：format=jsonl 返回 JSONL 纯文本，
     * markdown/md 返回 Markdown，其余返回 JSON 消息列表。
     *
     * @param id 会话标识
     * @param format 导出格式，可为空
     * @return 按格式返回的导出内容
     */
    @GetMapping(value = "/{id}/export", produces = MediaType.APPLICATION_JSON_VALUE)
    public Object export(@PathVariable String id, @RequestParam(required = false) String format) {
        conversationRepository
                .findConversation(id, currentTenant(), currentUser())
                .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        List<ConversationMessage> messages =
                conversationRepository
                        .listMessages(id, currentTenant(), currentUser(), 1000)
                        .reversed();
        if ("jsonl".equalsIgnoreCase(format))
            return org.springframework.http.ResponseEntity.ok()
                    .contentType(MediaType.TEXT_PLAIN)
                    .body(
                            com.shiyu.ai.conversation.implementation.domain.chat.codec
                                    .ConversationExchangeCodec.toJsonl(messages));
        if ("markdown".equalsIgnoreCase(format) || "md".equalsIgnoreCase(format))
            return org.springframework.http.ResponseEntity.ok()
                    .contentType(MediaType.TEXT_MARKDOWN)
                    .body(
                            com.shiyu.ai.conversation.implementation.domain.chat.codec
                                    .ConversationExchangeCodec.toMarkdown(messages));
        return Result.success(messages);
    }

    /**
     * 确认导入：消费预览令牌取回预览消息，新建会话并按序逐条追加（角色无法识别时
     * 按 USER）；内容为空或超过 4 MiB 返回 422，令牌无效或与内容不符时拒绝。
     *
     * @param request 导入格式、预览令牌、原文及新会话的场景/标题/平台/模型/systemPrompt
     * @return 导入完成后的会话
     */
   @PostMapping(
           value = "/import",
           consumes = {MediaType.APPLICATION_JSON_VALUE, MediaType.TEXT_PLAIN_VALUE})
   public Result<Conversation> importConversation(@RequestBody ImportRequest request) {
       validateImportPayload(request);
        List<
                        com.shiyu.ai.conversation.implementation.domain.chat.codec
                                .ConversationExchangeCodec.ImportedMessage>
                imported =
                        importPreviews.consume(
                                currentTenant(),
                                currentUser(),
                                request.previewToken,
                                request.format,
                                request.content);
        Conversation conversation =
                conversations.create(
                        currentTenant(),
                        currentUser(),
                        request.sceneType,
                        request.title,
                        request.platform,
                        request.model,
                        request.systemPrompt);
        for (var item : imported) {
            MessageRole role;
            try {
                role = MessageRole.valueOf(item.role().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                log.warn(
                        "导入消息角色无法识别，降级为 USER: conversationId={}, role={}",
                        conversation.id(),
                        item.role() == null || item.role().length() <= 64
                                ? item.role()
                                : item.role().substring(0, 64));
                role = MessageRole.USER;
            }
            Conversation current =
                    conversationRepository
                            .findConversation(conversation.id(), currentTenant(), currentUser())
                            .orElseThrow();
            conversations.appendMessage(
                    current, current.activeLeafMessageId(), role, item.content(), null, null);
        }
        return Result.success(
                conversationRepository
                        .findConversation(conversation.id(), currentTenant(), currentUser())
                        .orElse(conversation));
    }

    /**
     * 导入预览：按 format（默认 jsonl，markdown/md 走 Markdown）解析原文并暂存，
     * 签发一次性令牌供确认导入；内容为空或超过 4 MiB 返回 422，消息超过 10000 条拒绝。
     *
     * @param request 导入格式与原文（其余字段在确认导入时使用）
     * @return 含令牌、过期时间与解析消息的预览结果
     */
    @PostMapping("/import/preview")
    public Result<ConversationImportPreviewStore.Preview> importPreview(
            @RequestBody ImportRequest request) {
        validateImportPayload(request);
        String format =
                request.format == null
                        ? "jsonl"
                        : request.format.toLowerCase(java.util.Locale.ROOT);
        List<
                        com.shiyu.ai.conversation.implementation.domain.chat.codec
                                .ConversationExchangeCodec.ImportedMessage>
                imported =
                        "markdown".equals(format) || "md".equals(format)
                                ? com.shiyu.ai.conversation.implementation.domain.chat.codec
                                        .ConversationExchangeCodec.fromMarkdown(request.content)
                                : com.shiyu.ai.conversation.implementation.domain.chat.codec
                                        .ConversationExchangeCodec.fromJsonl(request.content);
        if (imported.size() > 10_000)
            throw new IllegalArgumentException("import contains too many messages");
        return Result.success(
                importPreviews.issue(
                        currentTenant(), currentUser(), format, request.content, imported));
    }

    private void validateImportPayload(ImportRequest request) {
        if (request == null || request.content == null || request.content.isBlank()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "import content is required");
        }
        if (request.content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                > 4 * 1024 * 1024) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT,
                    "import payload exceeds 4 MiB");
        }
    }

    private TenantId currentTenant() {
        return new TenantId(ActorContextHttpAdapter.tenantId());
    }

    private long currentUser() {
        return ActorContextHttpAdapter.userId();
    }

    /** 创建会话请求：场景（默认 general）、标题、平台/模型与可选 systemPrompt。 */
    @Data
    public static class CreateConversationRequest {
        private String sceneType = "general";
        /** 会话标题，可为空。 */
        private String title;

        /** 默认模型平台，可为空。 */
        private String platform;

        /** 默认模型，可为空。 */
        private String model;

        /** 首条 system 消息内容，可为空。 */
        private String systemPrompt;
    }

    /** 发送消息/创建生成请求：消息内容与可选的平台/模型覆盖。 */
    @Data
    public static class MessageRequest {
        private String content;
        /** 平台覆盖，可为空表示用会话默认。 */
        private String platform;

        /** 模型覆盖，可为空表示用会话默认。 */
        private String model;
    }

    /** 切换活跃叶请求：目标消息标识。 */
    @Data
    public static class ActiveLeafRequest {
        private String messageId;
    }

    /** 更新会话请求：可选的新标题与新状态名，未传保持原值。 */
    @Data
    public static class UpdateConversationRequest {
        private String title;
        /** 新状态枚举名，可为空表示保持原状态。 */
        private String status;
    }

    /**
     * 导入请求：格式（默认 jsonl）与原文用于预览，预览令牌与新会话的场景/标题/
     * 平台/模型/systemPrompt 用于确认导入。
     */
    @Data
    public static class ImportRequest {
        private String format = "jsonl";
        /** 预览签发的一次性令牌，确认导入时必填。 */
        private String previewToken;

        /** 新会话标题，可为空。 */
        private String title;

        /** 新会话场景类型，默认 general。 */
        private String sceneType = "general";

        /** 新会话默认模型平台，可为空。 */
        private String platform;

        /** 新会话默认模型，可为空。 */
        private String model;

        /** 新会话首条 system 消息内容，可为空。 */
        private String systemPrompt;

        /** 导入原文（JSONL 或 Markdown），必填且不超过 4 MiB。 */
        private String content;
    }

    /** 提示词预览片段：来源（角色名或检索来源）、内容与估算 token 数。 */
    public record PromptSegment(String source, String content, long estimatedTokens) {}

    /**
     * 提示词预览结果：活跃路径消息、来源片段、估算 token 总数、是否截断/估算、
     * 估算方式、模型参数、提示词哈希与检索上下文及轨迹。
     */
    public record PromptPreview(
            List<ConversationMessage> messages,
            List<PromptSegment> sources,
            long estimatedTokens,
            boolean truncated,
            boolean estimated,
            String estimator,
            java.util.Map<String, Object> modelParameters,
            String promptHash,
            List<ContextItem> contextItems,
            com.shiyu.ai.agent.contract.runtime.ContextTrace contextTrace) {
        public PromptPreview {
            contextItems = contextItems == null ? List.of() : List.copyOf(contextItems);
        }
    }

    private void requireMatchingFingerprint(
            TenantId tenantId, long ownerUserId, String operation, String key, String fingerprint) {
        if (idempotency.findFingerprint(tenantId, ownerUserId, operation, key)
                .filter(fingerprint::equals)
                .isEmpty()) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.CONFLICT,
                    "idempotency key was used for a different request");
        }
    }

    private Result<Conversation> replayOrConflict(
            String operation, String key, String fingerprint) {
        var existingId = idempotency.find(currentTenant(), currentUser(), operation, key);
        if (existingId.isPresent()) {
            requireMatchingFingerprint(currentTenant(), currentUser(), operation, key, fingerprint);
            return Result.success(
                    conversationRepository
                            .findConversation(existingId.get(), currentTenant(), currentUser())
                            .orElseThrow(() -> new IllegalStateException("idempotent conversation not found")));
        }
        throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT, "idempotency key is already in use");
    }

    private ChatMessage toModelMessage(ConversationMessage message) {
        return new ChatMessage(
                message.role().name().toLowerCase(),
                message.contentParts().stream()
                        .map(
                                p ->
                                        new ChatMessage.ContentPart(
                                                p.type(), p.text(), p.mediaUri(), p.mimeType()))
                        .toList());
    }

    private String sha256(String value) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(
                            java.security.MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            value.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException ex) {
            throw new IllegalStateException("unable to hash prompt", ex);
        }
    }
}
