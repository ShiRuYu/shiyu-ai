package com.shiyu.ai.conversation.implementation.domain.model;

import java.time.Instant;

/**
 * 生成事件：一次生成过程中的流式事件（增量文本、工具调用、完成等），
 * 按 sequence 落库供断线续传与回放，payload 为 JSON 文本。
 *
 * @param generationRunId 所属生成标识，非空
 * @param sequence 事件序号，同一生成内单调递增，不得为负
 * @param type 事件类型，非空
 * @param payload 事件载荷 JSON 文本，为 null 时归一为空串
 * @param createdAt 事件时间，为 null 时取当前时刻
 */
public record GenerationEvent(
        String generationRunId,
        int sequence,
        GenerationEventType type,
        String payload,
        Instant createdAt) {
    public GenerationEvent {
        if (generationRunId == null || generationRunId.isBlank())
            throw new IllegalArgumentException("generation run id is required");
        if (sequence < 0) throw new IllegalArgumentException("event sequence must be non-negative");
        if (type == null) throw new IllegalArgumentException("event type is required");
        payload = payload == null ? "" : payload;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
