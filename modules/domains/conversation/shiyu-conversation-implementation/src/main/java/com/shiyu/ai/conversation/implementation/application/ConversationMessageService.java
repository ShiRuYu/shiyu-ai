package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.IdempotencyRepository;
import com.shiyu.ai.kernel.context.TenantId;

import org.springframework.stereotype.Service;


/**
 * 会话消息发送的应用层编排：幂等指纹校验与回放判定、生成创建、准入拒绝回滚。
 *
 * <p>原先整套编排写在 {@code ConversationController.messageInternal} 中，无法脱离 Web 层单测；
 * 下沉到本服务后控制器只做参数绑定与状态码映射。幂等语义、回滚参数与拒绝原因与下沉前逐字一致，
 * 拒绝以 {@link ServiceException} 表达：整型业务码即建议的 HTTP 状态
 * （409 冲突、422 内容不合规、429 准入拒绝），消息即拒绝原因，由控制器
 * 映射为 HTTP 状态；不再自建与之同构的会话请求异常类型。
 */
@Service
public class ConversationMessageService {
    private final ConversationService conversations;
    private final ConversationRepository conversationRepository;
    private final GenerationRunner generationRunner;
    private final IdempotencyRepository idempotency;
    private final GenerationRepository generationRepository;

    /**
     * 组装消息发送编排所需的协作方。
     *
     * @param conversations 会话应用服务，负责创建消息生成与准入拒绝回滚
     * @param conversationRepository 会话仓储，用于校验会话归属并读取当前活跃叶
     * @param generationRunner 生成运行器，负责启动已创建的生成
     * @param idempotency 幂等仓储，用于指纹校验与回放查询
     * @param generationRepository 生成仓储，用于回放时读取既有生成
     */
    public ConversationMessageService(
            ConversationService conversations,
            ConversationRepository conversationRepository,
            GenerationRunner generationRunner,
            IdempotencyRepository idempotency,
            GenerationRepository generationRepository) {
        this.conversations = conversations;
        this.conversationRepository = conversationRepository;
        this.generationRunner = generationRunner;
        this.idempotency = idempotency;
        this.generationRepository = generationRepository;
    }

    /**
     * 向会话发送一条用户消息并启动生成，带幂等回放与准入拒绝回滚。
     *
     * <p>带幂等键且已有记录时校验指纹并回放既有生成（准入尚未完成时以冲突拒绝，提示重试）；
     * 创建生成时发生幂等冲突则回放或报冲突；启动被准入拒绝时回滚刚创建的生成并恢复活跃叶。
     *
     * @param tenantId 当前租户标识
     * @param ownerUserId 当前用户标识
     * @param conversationId 目标会话标识
     * @param idempotencyKey 幂等键，可为空表示不做幂等处理
     * @param content 消息内容，空白时拒绝
     * @param platform 指定平台，可为空表示沿用会话配置
     * @param model 指定模型，可为空表示沿用会话配置
     * @return 已启动（或回放）的生成运行记录
     * @throws ServiceException 内容空白、指纹不一致、回放未就绪、幂等冲突或准入拒绝时抛出
     * @throws IllegalArgumentException 会话不存在或不属于当前用户时抛出
     */
    public GenerationRun sendMessage(
            TenantId tenantId,
            long ownerUserId,
            String conversationId,
            String idempotencyKey,
            String content,
            String platform,
            String model) {
        if (content == null || content.isBlank())
            throw new ServiceException("message content is required", 422);
        String operation = "conversation.message:" + conversationId;
        boolean keyed = idempotencyKey != null && !idempotencyKey.isBlank();
        String fingerprint = IdempotencyRepository.fingerprint(content, platform, model);
        if (keyed) {
            var existingId = idempotency.find(tenantId, ownerUserId, operation, idempotencyKey);
            if (existingId.isPresent()) {
                requireMatchingFingerprint(
                        tenantId, ownerUserId, operation, idempotencyKey, fingerprint);
                return requireReplayableGeneration(existingId.get(), tenantId, ownerUserId);
            }
        }
        Conversation conversation =
                conversationRepository
                        .findConversation(conversationId, tenantId, ownerUserId)
                        .orElseThrow(() -> new IllegalArgumentException("conversation not found"));
        String previousLeaf = conversation.activeLeafMessageId();
        GenerationRun run;
        try {
            run =
                    conversations.createMessageGeneration(
                            conversation,
                            content,
                            platform,
                            model,
                            idempotency,
                            operation,
                            keyed ? idempotencyKey : null,
                            fingerprint,
                            Ids.hyphenated(),
                            Ids.hyphenated(),
                            null);
        } catch (IllegalStateException conflict) {
            if (keyed)
                return replayOrGenerationConflict(
                        tenantId, ownerUserId, operation, idempotencyKey, fingerprint);
            throw new ServiceException(conflict.getMessage(), 409, conflict);
        }
        try {
            generationRunner.start(run, tenantId, ownerUserId);
        } catch (GenerationAdmissionException denied) {
            conversations.rollbackRejectedGeneration(
                    run,
                    tenantId,
                    ownerUserId,
                    true,
                    true,
                    previousLeaf,
                    operation,
                    keyed ? idempotencyKey : null);
            throw new ServiceException(denied.errorCode(), 429, denied);
        }
        return run;
    }

    /**
     * 校验幂等键已记录的请求指纹与本次请求一致，不一致说明同一键被用于不同请求。
     *
     * @param tenantId 当前租户标识
     * @param ownerUserId 当前用户标识
     * @param operation 幂等操作名（按会话区分）
     * @param key 幂等键
     * @param fingerprint 本次请求的指纹
     * @throws ServiceException 指纹缺失或不一致时以冲突抛出
     */
    private void requireMatchingFingerprint(
            TenantId tenantId, long ownerUserId, String operation, String key, String fingerprint) {
        if (idempotency
                .findFingerprint(tenantId, ownerUserId, operation, key)
                .filter(fingerprint::equals)
                .isEmpty()) {
            throw new ServiceException(
                    "idempotency key was used for a different request", 409);
        }
    }

    /**
     * 读取幂等回放的既有生成；准入尚未落定（记录缺失或仍为已创建状态）时拒绝回放并提示重试。
     *
     * @param generationId 幂等记录指向的生成标识
     * @param tenantId 当前租户标识
     * @param ownerUserId 当前用户标识
     * @return 可回放的既有生成运行记录
     * @throws ServiceException 生成缺失或准入未完成时以冲突抛出
     */
    private GenerationRun requireReplayableGeneration(
            String generationId, TenantId tenantId, long ownerUserId) {
        GenerationRun generation =
                generationRepository
                        .find(generationId, tenantId, ownerUserId)
                        .orElseThrow(
                                () ->
                                        new ServiceException(
                                                "generation admission is being finalized;"
                                                        + " retry the request",
                                                409));
        if (generation.status() == GenerationStatus.CREATED) {
            throw new ServiceException(
                    "generation admission is still in progress; retry the request", 409);
        }
        return generation;
    }

    /**
     * 创建生成撞上幂等冲突后的回放判定：已有记录且指纹一致则回放，否则报冲突。
     *
     * @param tenantId 当前租户标识
     * @param ownerUserId 当前用户标识
     * @param operation 幂等操作名（按会话区分）
     * @param key 幂等键
     * @param fingerprint 本次请求的指纹
     * @return 回放的既有生成运行记录
     * @throws ServiceException 无既有记录或指纹不一致时以冲突抛出
     */
    private GenerationRun replayOrGenerationConflict(
            TenantId tenantId, long ownerUserId, String operation, String key, String fingerprint) {
        var existingId = idempotency.find(tenantId, ownerUserId, operation, key);
        if (existingId.isPresent()) {
            requireMatchingFingerprint(tenantId, ownerUserId, operation, key, fingerprint);
            return requireReplayableGeneration(existingId.get(), tenantId, ownerUserId);
        }
        throw new ServiceException("idempotency key is already in use", 409);
    }
}
