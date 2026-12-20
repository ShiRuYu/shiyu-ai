package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.ContentPart;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEvent;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.model.MessageStatus;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.IdempotencyRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.model.contract.model.ChatErrorCode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 会话与消息树的应用服务：创建/分支会话、追加消息并推进活跃叶、创建生成记录，
 * 以及幂等创建与准入拒绝后的回滚。
 *
 * <p>消息以父链构成树，活跃叶决定当前分支；追加与生成创建都以会话版本做乐观锁，
 * 并发修改时拒绝而非覆盖。所有操作按会话的租户与所有者隔离。
 */
@Service
public class ConversationService {
    /** 会话仓储，负责会话与消息的读写及活跃叶维护。 */
    private final ConversationRepository repository;

    /** 生成仓储，负责生成记录的创建与状态推进。 */
    private final GenerationRepository generationRepository;
    private final IdempotencyRepository idempotencyRepository;

    /**
     * 创建不带幂等仓储的服务（测试与手工装配用）；幂等创建路径在此装配下不可用。
     *
     * @param repository 会话仓储
     * @param generationRepository 生成仓储
     */
    public ConversationService(
            ConversationRepository repository, GenerationRepository generationRepository) {
        this(repository, generationRepository, null);
    }

    @Autowired
    public ConversationService(
            ConversationRepository repository,
            GenerationRepository generationRepository,
            IdempotencyRepository idempotencyRepository) {
        this.repository = repository;
        this.generationRepository = generationRepository;
        this.idempotencyRepository = idempotencyRepository;
    }

    /**
     * 创建一个 ACTIVE 会话：标题为空时用默认标题，非空 systemPrompt 作为首条 system
     * 消息追加并成为活跃叶。
     *
     * @param tenantId 会话所属租户，不可为空
     * @param ownerUserId 会话所有者
     * @param sceneType 场景类型（如 general/rag），决定提示词上下文检索
     * @param title 会话标题，可为空
     * @param platform 默认模型平台，可为空
     * @param model 默认模型，可为空
     * @param systemPrompt 首条 system 消息内容，可为空表示不预置
     * @return 已落库的会话（预置 system 消息时为回读的最新状态）
     */
    public Conversation create(
            TenantId tenantId,
            long ownerUserId,
            String sceneType,
            String title,
            String platform,
            String model,
            String systemPrompt) {
        return createWithId(
                UUID.randomUUID().toString(),
                tenantId,
                ownerUserId,
                sceneType,
                title,
                platform,
                model,
                systemPrompt);
    }

    @Transactional
    public Conversation createIdempotent(
            TenantId tenantId,
            long ownerUserId,
            String sceneType,
            String title,
            String platform,
            String model,
            String systemPrompt,
            String operation,
            String key,
            String fingerprint,
            String conversationId) {
        if (idempotencyRepository == null
                || !idempotencyRepository.claim(
                        tenantId,
                        ownerUserId,
                        operation,
                        key,
                        fingerprint,
                        conversationId)) {
            throw new IllegalStateException("idempotency key is already in use");
        }
        return createWithId(
                conversationId,
                tenantId,
                ownerUserId,
                sceneType,
                title,
                platform,
                model,
                systemPrompt);
    }

    private Conversation createWithId(
            String conversationId,
            TenantId tenantId,
            long ownerUserId,
            String sceneType,
            String title,
            String platform,
            String model,
            String systemPrompt) {
        tenantId = Objects.requireNonNull(tenantId, "tenantId must not be null");
        Instant now = Instant.now();
        Conversation conversation =
                new Conversation(
                        conversationId,
                        tenantId.value(),
                        ownerUserId,
                        sceneType,
                        title == null || title.isBlank() ? "New conversation" : title.trim(),
                        ConversationStatus.ACTIVE,
                        null,
                        null,
                        null,
                        null,
                        platform,
                        model,
                        0,
                        now,
                        now);
        repository.insertConversation(conversation);
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            appendMessage(conversation, null, MessageRole.SYSTEM, systemPrompt, null, null);
            return repository
                    .findConversation(conversation.id(), tenantId, ownerUserId)
                    .orElse(conversation);
        }
        return conversation;
    }

    /**
     * 从源会话的某条消息分叉出新会话：继承租户、所有者、场景、标题、摘要与模型设置，
     * 父会话与分叉点指向源会话及该消息，活跃叶即分叉消息；不复制消息本身。
     *
     * @param source 源会话
     * @param messageId 分叉点消息标识，须属于源会话（由调用方校验）
     * @return 已落库的新分支会话
     */
    public Conversation branch(Conversation source, String messageId) {
        Instant now = Instant.now();
        Conversation branch =
                new Conversation(
                        UUID.randomUUID().toString(),
                        source.tenantId(),
                        source.ownerUserId(),
                        source.sceneType(),
                        source.title(),
                        ConversationStatus.ACTIVE,
                        source.id(),
                        messageId,
                        messageId,
                        source.rollingSummary(),
                        source.platform(),
                        source.model(),
                        0,
                        now,
                        now);
        repository.insertConversation(branch);
        return branch;
    }

    /**
     * 在当前活跃叶之后追加一条用户消息并把活跃叶推进到新消息。
     *
     * @param conversation 目标会话，须为 ACTIVE
     * @param content 用户消息文本
     * @return 已落库的用户消息
     */
    public ConversationMessage appendUserMessage(Conversation conversation, String content) {
        return appendMessage(
                conversation,
                conversation.activeLeafMessageId(),
                MessageRole.USER,
                content,
                null,
                null);
    }

    @Transactional
    public GenerationRun createMessageGeneration(
            Conversation conversation,
            String content,
            String platform,
            String model,
            IdempotencyRepository idempotency,
            String operation,
            String key,
            String fingerprint,
            String runId,
            String inputMessageId,
            String speakerId) {
        TenantId tenantId = new TenantId(conversation.tenantId());
        if (key != null
                && !key.isBlank()
                && !idempotency.claim(
                        tenantId,
                        conversation.ownerUserId(),
                        operation,
                        key,
                        fingerprint,
                        runId)) {
            throw new IllegalStateException("idempotency key is already in use");
        }
        ConversationMessage message =
                appendMessageInternal(
                        conversation,
                        conversation.activeLeafMessageId(),
                        MessageRole.USER,
                        content,
                        null,
                        null,
                        null,
                        true,
                        inputMessageId);
        Conversation latest =
                repository
                        .findConversation(conversation.id(), tenantId, conversation.ownerUserId())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        GenerationRun run =
                newGeneration(latest, message, speakerId, platform, model, runId);
        generationRepository.insert(run);
        return run;
    }

    @Transactional
    public GenerationRun createGenerationIdempotent(
            Conversation conversation,
            ConversationMessage input,
            String platform,
            String model,
            String operation,
            String key,
            String fingerprint,
            String runId,
            boolean moveLeaf) {
        TenantId tenantId = new TenantId(conversation.tenantId());
        if (idempotencyRepository == null
                || !idempotencyRepository.claim(
                        tenantId,
                        conversation.ownerUserId(),
                        operation,
                        key,
                        fingerprint,
                        runId)) {
            throw new IllegalStateException("idempotency key is already in use");
        }
        Conversation latest =
                repository
                        .findConversation(conversation.id(), tenantId, conversation.ownerUserId())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        if (!moveLeaf && !input.id().equals(latest.activeLeafMessageId())) {
            throw new IllegalStateException("conversation was modified");
        }
        if (moveLeaf && !input.id().equals(latest.activeLeafMessageId())) {
            Conversation moved =
                    new Conversation(
                            latest.id(), latest.tenantId(), latest.ownerUserId(), latest.sceneType(),
                            latest.title(), latest.status(), latest.parentConversationId(),
                            latest.branchFromMessageId(), input.id(), latest.rollingSummary(),
                            latest.platform(), latest.model(), latest.version() + 1,
                            latest.createdAt(), Instant.now());
            if (repository.updateConversation(moved, latest.version()) != 1) {
                throw new IllegalStateException("conversation was modified");
            }
            latest = moved;
        }
        GenerationRun run = newGeneration(latest, input, null, platform, model, runId);
        generationRepository.insert(run);
        return run;
    }

    @Transactional
    public void rollbackRejectedGeneration(
            GenerationRun run,
            TenantId tenantId,
            long ownerUserId,
            boolean deleteInputMessage,
            boolean restoreLeaf,
            String previousLeaf,
            String operation,
            String key) {
        if (generationRepository.deleteCreated(run.id(), tenantId, ownerUserId) != 1) {
            return;
        }
        if (restoreLeaf || deleteInputMessage) {
            Conversation conversation =
                    repository.findConversation(run.conversationId(), tenantId, ownerUserId).orElse(null);
            if (conversation != null && restoreLeaf
                    && run.inputMessageId().equals(conversation.activeLeafMessageId())) {
                Conversation restored =
                        new Conversation(
                                conversation.id(), conversation.tenantId(), conversation.ownerUserId(),
                                conversation.sceneType(), conversation.title(), conversation.status(),
                                conversation.parentConversationId(), conversation.branchFromMessageId(),
                                previousLeaf, conversation.rollingSummary(), conversation.platform(),
                                conversation.model(), conversation.version() + 1,
                                conversation.createdAt(), Instant.now());
                int restoredRows = repository.updateConversation(restored, conversation.version());
                if (restoredRows != 1) {
                    throw new IllegalStateException(
                            "conversation was modified while rolling back rejected generation");
                }
            }
            if (conversation != null
                    && deleteInputMessage
                    && (!restoreLeaf
                            || run.inputMessageId().equals(conversation.activeLeafMessageId()))) {
                repository.deleteMessage(run.inputMessageId(), tenantId, ownerUserId);
            }
        }
        if (idempotencyRepository != null && key != null && !key.isBlank()) {
            idempotencyRepository.deleteClaim(
                    tenantId, ownerUserId, operation, key, run.id());
        }
    }

    /**
     * 追加一条消息并把活跃叶推进到它：序号取现有最大序号加一；会话版本乐观锁失败
     * （并发修改）时删除刚插入的消息并抛 IllegalStateException，不覆盖他人进展。
     *
     * @param conversation 目标会话，须为 ACTIVE
     * @param parentMessageId 父消息标识，决定消息在树中的位置，可为空表示根消息
     * @param role 消息角色
     * @param content 文本内容，parts 为空时包装为单个文本片段
     * @param parts 多模态内容片段，可为空表示只用 content
     * @param toolCall 工具调用载荷，可为空
     * @return 已落库的消息
     */
    public ConversationMessage appendMessage(
            Conversation conversation,
            String parentMessageId,
            MessageRole role,
            String content,
            List<ContentPart> parts,
            java.util.Map<String, Object> toolCall) {
        return appendMessage(conversation, parentMessageId, role, content, parts, toolCall, null);
    }

    /**
     * 同 {@link #appendMessage(Conversation, String, MessageRole, String, List,
     * java.util.Map)}，另记录来源消息（编辑消息时指向被编辑的原消息）。
     *
     * @param conversation 目标会话，须为 ACTIVE
     * @param parentMessageId 父消息标识，决定消息在树中的位置，可为空表示根消息
     * @param role 消息角色
     * @param content 文本内容，parts 为空时包装为单个文本片段
     * @param parts 多模态内容片段，可为空表示只用 content
     * @param toolCall 工具调用载荷，可为空
     * @param sourceMessageId 来源消息标识，可为空
     * @return 已落库的消息
     */
    public ConversationMessage appendMessage(
            Conversation conversation,
            String parentMessageId,
            MessageRole role,
            String content,
            List<ContentPart> parts,
            java.util.Map<String, Object> toolCall,
            String sourceMessageId) {
        return appendMessageInternal(conversation, parentMessageId, role, content,
                parts, toolCall, sourceMessageId, true, UUID.randomUUID().toString());
    }

    @Transactional
    public ConversationMessage appendMessageIdempotent(
            Conversation conversation,
            String parentMessageId,
            MessageRole role,
            String content,
            String sourceMessageId,
            IdempotencyRepository idempotency,
            String operation,
            String key,
            String fingerprint,
            String messageId) {
        TenantId tenantId = new TenantId(conversation.tenantId());
        if (!idempotency.claim(
                tenantId,
                conversation.ownerUserId(),
                operation,
                key,
                fingerprint,
                messageId)) {
            throw new IllegalStateException("idempotency key is already in use");
        }
        return appendMessageInternal(
                conversation,
                parentMessageId,
                role,
                content,
                null,
                null,
                sourceMessageId,
                true,
                messageId);
    }

    /** 在先前的分支上保存回复，同时保持当前选中的活跃轮次不变。 */
    public ConversationMessage appendMessagePreservingLeaf(
            Conversation conversation,
            String parentMessageId,
            MessageRole role,
            String content,
            List<ContentPart> parts,
            java.util.Map<String, Object> toolCall) {
        return appendMessageInternal(conversation, parentMessageId, role, content,
                parts, toolCall, null, false, UUID.randomUUID().toString());
    }

    private ConversationMessage appendMessageInternal(
            Conversation conversation,
            String parentMessageId,
            MessageRole role,
            String content,
            List<ContentPart> parts,
            java.util.Map<String, Object> toolCall,
            String sourceMessageId,
            boolean advanceLeaf,
            String messageId) {
        if (conversation.status() != ConversationStatus.ACTIVE) {
            throw new IllegalStateException("conversation is not active");
        }
        List<ConversationMessage> current =
                repository.listMessages(
                        conversation.id(),
                        new TenantId(conversation.tenantId()),
                        conversation.ownerUserId(),
                        1000);
        int sequence =
                current.stream().mapToInt(ConversationMessage::sequence).max().orElse(-1) + 1;
        Instant now = Instant.now();
        ConversationMessage message =
                new ConversationMessage(
                        messageId,
                        conversation.id(),
                        parentMessageId,
                        sourceMessageId,
                        role,
                        parts == null ? List.of(ContentPart.text(content)) : parts,
                        toolCall,
                        MessageStatus.COMPLETED,
                        sequence,
                        null,
                        now,
                        now);
        repository.insertMessage(message);
        int updated =
                repository.updateConversation(
                        new Conversation(
                                conversation.id(),
                                conversation.tenantId(),
                                conversation.ownerUserId(),
                                conversation.sceneType(),
                                conversation.title(),
                                conversation.status(),
                                conversation.parentConversationId(),
                                conversation.branchFromMessageId(),
                                advanceLeaf ? message.id() : conversation.activeLeafMessageId(),
                                conversation.rollingSummary(),
                                conversation.platform(),
                                conversation.model(),
                                conversation.version() + 1,
                                conversation.updatedAt(),
                                now),
                        conversation.version());
        if (updated != 1) {
            repository.deleteMessage(
                    message.id(),
                    new TenantId(conversation.tenantId()),
                    conversation.ownerUserId());
            throw new IllegalStateException(
                    "conversation was modified; retry against the latest active leaf");
        }
        return message;
    }

    /**
     * 为活跃叶用户消息创建一条 CREATED 状态的生成记录（无指定发言者）；输入不属于
     * 会话、不是活跃叶、或该消息已有运行中生成时拒绝。仅落记录，不启动执行。
     *
     * @param conversation 目标会话
     * @param userMessage 作为生成输入的用户消息，须属于该会话且为活跃叶
     * @param platform 本次生成使用的模型平台（原样存入记录）
     * @param model 本次生成使用的模型（原样存入记录）
     * @return 已落库的生成记录
     */
    public GenerationRun createGeneration(
            Conversation conversation,
            ConversationMessage userMessage,
            String platform,
            String model) {
        return createGeneration(conversation, userMessage, platform, model, null);
    }

    /**
     * 同 {@link #createGeneration(Conversation, ConversationMessage, String, String)}，
     * 另指定群聊发言者。
     *
     * @param conversation 目标会话
     * @param userMessage 作为生成输入的用户消息，须属于该会话且为活跃叶
     * @param platform 本次生成使用的模型平台（原样存入记录）
     * @param model 本次生成使用的模型（原样存入记录）
     * @param speakerId 群聊发言者标识，单聊可为空
     * @return 已落库的生成记录
     */
    public GenerationRun createGeneration(
            Conversation conversation,
            ConversationMessage userMessage,
            String platform,
            String model,
            String speakerId) {
        if (conversation == null
                || userMessage == null
                || !conversation.id().equals(userMessage.conversationId())) {
            throw new IllegalArgumentException("generation input does not belong to conversation");
        }
        if (conversation.activeLeafMessageId() != null
                && !conversation.activeLeafMessageId().equals(userMessage.id())) {
            throw new IllegalStateException("generation input is not the active conversation leaf");
        }
        if (generationRepository.hasRunning(
                conversation.id(),
                userMessage.id(),
                new TenantId(conversation.tenantId()),
                conversation.ownerUserId())) {
            throw new IllegalStateException("a generation is already running for this message");
        }
        GenerationRun generation =
                newGeneration(conversation, userMessage, speakerId, platform, model, null);
        generationRepository.insert(generation);
        return generation;
    }

    private GenerationRun newGeneration(
            Conversation conversation,
            ConversationMessage userMessage,
            String speakerId,
            String platform,
            String model,
            String id) {
        Instant now = Instant.now();
        return new GenerationRun(
                        id == null ? UUID.randomUUID().toString() : id,
                        conversation.id(),
                        userMessage.id(),
                        null,
                        speakerId,
                        platform,
                        model,
                        GenerationStatus.CREATED,
                        0,
                        0,
                        0,
                        null,
                        -1,
                        false,
                        0,
                        now,
                        now);
    }

    /**
     * 把一次已在外部完成的生成补录进会话：创建生成记录并直接推进到 COMPLETED，
     * 助手回复作为新消息挂在输入消息之后并成为活跃叶，同时补写 STARTED/DELTA/USAGE
     * 事件；任一步冲突则把记录落为 FAILED 后原样抛出。
     *
     * @param conversation 目标会话（内部回读最新状态）
     * @param input 作为生成输入的用户消息
     * @param answer 已生成的助手回复文本，可为空按空串记录
     * @param platform 实际使用的模型平台
     * @param model 实际使用的模型
     * @param promptTokens 实际提示词 token 数
     * @param completionTokens 实际回复 token 数
     * @return 已完成的生成记录
     */
    public GenerationRun recordCompletedGeneration(
            Conversation conversation,
            ConversationMessage input,
            String answer,
            String platform,
            String model,
            long promptTokens,
            long completionTokens) {
        return recordCompletedGeneration(
                conversation,
                input,
                answer,
                platform,
                model,
                promptTokens,
                completionTokens,
                null,
                null);
    }

    /**
     * 同上补录已完成生成；runtime 与 runtimeRun 均非空时改为链接 runtime 运行记录，
     * 事件与用量写入 runtime 而非生成事件表，终态事件随完成一并落定。
     *
     * @param conversation 目标会话（内部回读最新状态）
     * @param input 作为生成输入的用户消息
     * @param answer 已生成的助手回复文本，可为空按空串记录
     * @param platform 实际使用的模型平台
     * @param model 实际使用的模型
     * @param promptTokens 实际提示词 token 数
     * @param completionTokens 实际回复 token 数
     * @param runtime Agent runtime 端口，可为空
     * @param runtimeRun 待链接的 runtime 运行记录，可为空
     * @return 已完成的生成记录
     */
    public GenerationRun recordCompletedGeneration(
            Conversation conversation,
            ConversationMessage input,
            String answer,
            String platform,
            String model,
            long promptTokens,
            long completionTokens,
            AiRuntimePort runtime,
            AiRun runtimeRun) {
        conversation =
                repository
                        .findConversation(
                                conversation.id(),
                                new TenantId(conversation.tenantId()),
                                conversation.ownerUserId())
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        GenerationRun created = createGeneration(conversation, input, platform, model);
        GenerationRun running = created.transition(GenerationStatus.RUNNING);
        if (generationRepository.update(running, created.version()) != 1) {
            throw new IllegalStateException("stored generation admission conflict");
        }
        Instant now = Instant.now();
        String content = answer == null ? "" : answer;
        ConversationMessage assistant =
                new ConversationMessage(
                        UUID.randomUUID().toString(),
                        conversation.id(),
                        input.id(),
                        null,
                        MessageRole.ASSISTANT,
                        List.of(ContentPart.text(content)),
                        java.util.Map.of(),
                        MessageStatus.COMPLETED,
                        input.sequence() + 1,
                        created.id(),
                        now,
                        now);
        Conversation latest =
                repository
                        .findConversation(
                                conversation.id(),
                                new TenantId(conversation.tenantId()),
                                conversation.ownerUserId())
                        .orElse(conversation);
        Conversation updated =
                new Conversation(
                        latest.id(), latest.tenantId(), latest.ownerUserId(), latest.sceneType(),
                        latest.title(), latest.status(), latest.parentConversationId(),
                        latest.branchFromMessageId(), assistant.id(), latest.rollingSummary(),
                        latest.platform(), latest.model(), latest.version() + 1,
                        latest.createdAt(), now);
        try {
            if (runtime != null && runtimeRun != null) {
                runtimeRun = runtime.linkGeneration(runtimeRun, created.id());
                runtime.append(runtimeRun, AiRunEventType.MODEL_DELTA, "{}", true);
                runtime.append(
                        runtimeRun,
                        AiRunEventType.MODEL_USAGE,
                        "{\"promptTokens\":" + promptTokens + ",\"completionTokens\":"
                                + completionTokens + ",\"estimated\":false}",
                        true);
                runtime.recordUsage(
                        runtimeRun.id(), runtimeRun.tenantId(), runtimeRun.ownerUserId().value(),
                        promptTokens, completionTokens, false, null);
            } else {
                generationRepository.appendEvent(
                        new GenerationEvent(created.id(), 0, GenerationEventType.STARTED, "{}", now),
                        new TenantId(conversation.tenantId()));
                if (!content.isEmpty())
                    generationRepository.appendEvent(
                            new GenerationEvent(created.id(), 1, GenerationEventType.DELTA, content, now),
                            new TenantId(conversation.tenantId()));
                generationRepository.appendEvent(
                        new GenerationEvent(
                                created.id(), 2, GenerationEventType.USAGE,
                                "{\"promptTokens\":" + promptTokens + ",\"completionTokens\":"
                                        + completionTokens + ",\"estimated\":false}", now),
                        new TenantId(conversation.tenantId()));
            }
            GenerationRun completed = running.transition(GenerationStatus.COMPLETED);
            completed =
                    new GenerationRun(
                            completed.id(), completed.conversationId(), completed.inputMessageId(),
                            assistant.id(), completed.speakerId(), completed.platform(), completed.model(),
                            completed.status(), promptTokens, completionTokens,
                            java.time.Duration.between(created.createdAt(), now).toMillis(), null,
                            3, false, completed.version(), completed.createdAt(), now,
                            runtimeRun == null ? null : runtimeRun.id());
            List<AiRunEventType> finalRuntimeEvents =
                    runtimeRun == null
                            ? List.of()
                            : List.of(
                                    AiRunEventType.MODEL_COMPLETED,
                                    AiRunEventType.STEP_COMPLETED,
                                    AiRunEventType.TURN_COMPLETED);
            if (repository.completeGeneration(
                            completed, running.version(), assistant, updated, latest.version(),
                            finalRuntimeEvents) != 1) {
                throw new IllegalStateException("stored generation completion conflict");
            }
            return completed;
        } catch (RuntimeException failure) {
            GenerationRun failed = running.transition(GenerationStatus.FAILED);
            String errorCode = ChatErrorCode.classify(failure).code();
            GenerationRun terminal =
                    new GenerationRun(
                            failed.id(), failed.conversationId(), failed.inputMessageId(), null,
                            failed.speakerId(), failed.platform(), failed.model(), failed.status(),
                            promptTokens, completionTokens,
                            java.time.Duration.between(created.createdAt(), Instant.now()).toMillis(),
                            errorCode, 3, false, failed.version(), failed.createdAt(), Instant.now(),
                            runtimeRun == null ? null : runtimeRun.id());
            try {
                if (repository.transitionRunningGeneration(
                                terminal, running.version(), conversation.ownerUserId(), List.of())
                        == 1
                        && runtimeRun == null) {
                    generationRepository.appendEvent(
                            new GenerationEvent(
                                    created.id(),
                                    3,
                                    GenerationEventType.FAILED,
                                    GenerationFinisher.failurePayload(
                                            errorCode,
                                            failure.getMessage(),
                                            null,
                                            failure.getClass().getSimpleName()),
                                    Instant.now()),
                            new TenantId(conversation.tenantId()));
                }
            } catch (RuntimeException compensationFailure) {
                failure.addSuppressed(compensationFailure);
            }
            throw failure;
        }
    }
}
