package com.shiyu.ai.conversation.contract.model;

import java.time.Instant;

/**
 * 一次会话生成的持久化记录：从输入消息到助手回复的完整生成过程，
 * 状态经 {@link #transition} 受控流转（CREATED→RUNNING→终态），
 * version 每次流转递增作乐观锁，事件序号供流式回放对齐。
 *
 * @param id 生成标识，非空
 * @param conversationId 所属会话标识，非空
 * @param inputMessageId 触发生成的输入消息标识，可为 null
 * @param assistantMessageId 生成产出的助手消息标识，未产出为 null
 * @param speakerId 群聊发言者标识，单聊为 null
 * @param platform 模型平台代码，可为 null
 * @param model 实际使用的模型名，可为 null
 * @param status 生成状态，非空
 * @param promptTokens 输入 token 数
 * @param completionTokens 输出 token 数
 * @param latencyMs 生成耗时毫秒
 * @param errorCode 失败错误码，成功或未结束为 null
 * @param lastEventSequence 已写入的最后一个事件序号，-1 表示尚无事件
 * @param cancelRequested 是否已请求取消（协作式取消标记）
 * @param version 乐观锁版本，每次状态流转递增
 * @param createdAt 创建时间
 * @param updatedAt 最后更新时间
 * @param runtimeRunId 关联的 AI 运行标识（AiRun），未关联为 null
 */
public record GenerationRun(
        String id,
        String conversationId,
        String inputMessageId,
        String assistantMessageId,
        String speakerId,
        String platform,
        String model,
        GenerationStatus status,
        long promptTokens,
        long completionTokens,
        long latencyMs,
        String errorCode,
        int lastEventSequence,
        boolean cancelRequested,
        long version,
        Instant createdAt,
        Instant updatedAt,
        String runtimeRunId) {
    /**
     * 兼容构造：不带 runtimeRunId（关联 AI 运行标识置 null）。
     *
     * @param id 生成标识，非空
     * @param conversationId 所属会话标识，非空
     * @param inputMessageId 触发生成的输入消息标识，可为 null
     * @param assistantMessageId 生成产出的助手消息标识，未产出为 null
     * @param speakerId 群聊发言者标识，单聊为 null
     * @param platform 模型平台代码，可为 null
     * @param model 实际使用的模型名，可为 null
     * @param status 生成状态，非空
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 生成耗时毫秒
     * @param errorCode 失败错误码，成功或未结束为 null
     * @param lastEventSequence 已写入的最后一个事件序号，-1 表示尚无事件
     * @param cancelRequested 是否已请求取消（协作式取消标记）
     * @param version 乐观锁版本
     * @param createdAt 创建时间
     * @param updatedAt 最后更新时间
     */
    public GenerationRun(
            String id,
            String conversationId,
            String inputMessageId,
            String assistantMessageId,
            String speakerId,
            String platform,
            String model,
            GenerationStatus status,
            long promptTokens,
            long completionTokens,
            long latencyMs,
            String errorCode,
            int lastEventSequence,
            boolean cancelRequested,
            long version,
            Instant createdAt,
            Instant updatedAt) {
        this(
                id,
                conversationId,
                inputMessageId,
                assistantMessageId,
                speakerId,
                platform,
                model,
                status,
                promptTokens,
                completionTokens,
                latencyMs,
                errorCode,
                lastEventSequence,
                cancelRequested,
                version,
                createdAt,
                updatedAt,
                null);
    }

    /**
     * 兼容构造：单聊场景，speakerId 与 runtimeRunId 均置 null。
     *
     * @param id 生成标识，非空
     * @param conversationId 所属会话标识，非空
     * @param inputMessageId 触发生成的输入消息标识，可为 null
     * @param assistantMessageId 生成产出的助手消息标识，未产出为 null
     * @param platform 模型平台代码，可为 null
     * @param model 实际使用的模型名，可为 null
     * @param status 生成状态，非空
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 生成耗时毫秒
     * @param errorCode 失败错误码，成功或未结束为 null
     * @param lastEventSequence 已写入的最后一个事件序号，-1 表示尚无事件
     * @param cancelRequested 是否已请求取消（协作式取消标记）
     * @param version 乐观锁版本
     * @param createdAt 创建时间
     * @param updatedAt 最后更新时间
     */
    public GenerationRun(
            String id,
            String conversationId,
            String inputMessageId,
            String assistantMessageId,
            String platform,
            String model,
            GenerationStatus status,
            long promptTokens,
            long completionTokens,
            long latencyMs,
            String errorCode,
            int lastEventSequence,
            boolean cancelRequested,
            long version,
            Instant createdAt,
            Instant updatedAt) {
        this(
                id,
                conversationId,
                inputMessageId,
                assistantMessageId,
                null,
                platform,
                model,
                status,
                promptTokens,
                completionTokens,
                latencyMs,
                errorCode,
                lastEventSequence,
                cancelRequested,
                version,
                createdAt,
                updatedAt,
                null);
    }

    public GenerationRun {
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("generation run id is required");
        if (conversationId == null || conversationId.isBlank())
            throw new IllegalArgumentException("conversation id is required");
        if (status == null) throw new IllegalArgumentException("generation status is required");
        if (lastEventSequence < -1)
            throw new IllegalArgumentException("last event sequence is invalid");
    }

    public GenerationRun transition(GenerationStatus next) {
        if (next == null) throw new IllegalArgumentException("next status is required");
        boolean valid =
                (status == GenerationStatus.CREATED
                                && (next == GenerationStatus.RUNNING
                                        || next == GenerationStatus.FAILED
                                        || next == GenerationStatus.CANCELLED))
                        || (status == GenerationStatus.RUNNING
                                && (next == GenerationStatus.COMPLETED
                                        || next == GenerationStatus.CANCELLED
                                        || next == GenerationStatus.FAILED));
        if (!valid)
            throw new IllegalStateException(
                    "invalid generation transition " + status + " -> " + next);
        return new GenerationRun(
                id,
                conversationId,
                inputMessageId,
                assistantMessageId,
                speakerId,
                platform,
                model,
                next,
                promptTokens,
                completionTokens,
                latencyMs,
                errorCode,
                lastEventSequence,
                cancelRequested,
                version + 1,
                createdAt,
                Instant.now(),
                runtimeRunId);
    }

    public GenerationRun withRuntimeRunId(String id) {
        return new GenerationRun(
                this.id,
                conversationId,
                inputMessageId,
                assistantMessageId,
                speakerId,
                platform,
                model,
                status,
                promptTokens,
                completionTokens,
                latencyMs,
                errorCode,
                lastEventSequence,
                cancelRequested,
                version,
                createdAt,
                updatedAt,
                id);
    }
}
