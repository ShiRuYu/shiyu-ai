package com.shiyu.ai.model.implementation.domain.event;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.util.UUID;

/**
 * 一次嵌入调用的计量事件：记录模型、输入规模、向量数与耗时，并携带租户、用户、来源与关联标识供用量统计归属。
 */
public class EmbeddingCallEvent {

    /**
     * 实际执行嵌入的模型名称。
     */
    private final String model;
    /**
     * 输入文本总长度（字符数）。
     */
    private final int textLength;
    /**
     * 输入估算 token 数。
     */
    private final int estimatedTokens;
    /**
     * 本次生成的向量个数。
     */
    private final int vectorCount;
    /**
     * 调用耗时，毫秒。
     */
    private final long latencyMs;

    /**
     * 来源对象标识，空缺时生成随机 UUID。
     */
    private final String sourceId;

    /**
     * 调用所属租户，可为 null。
     */
    private final TenantId tenantId;
    /**
     * 发起调用的用户，可为 null。
     */
    private final UserId userId;
    /**
     * 链路关联 ID，空缺时随机生成。
     */
    private final CorrelationId correlationId;

    /**
     * 创建计量事件。无租户/用户信息时使用，来源标识与关联 ID 自动生成。
     *
     * @param model 嵌入模型名称
     * @param textLength 输入文本总长度（字符数）
     * @param estimatedTokens 输入估算 token 数
     * @param vectorCount 生成的向量个数
     * @param latencyMs 调用耗时，毫秒
     */
    public EmbeddingCallEvent(
            String model, int textLength, int estimatedTokens, int vectorCount, long latencyMs) {
        this(model, textLength, estimatedTokens, vectorCount, latencyMs, null);
    }

    /**
     * 创建计量事件。带租户归属，来源标识与关联 ID 自动生成。
     *
     * @param model 嵌入模型名称
     * @param textLength 输入文本总长度（字符数）
     * @param estimatedTokens 输入估算 token 数
     * @param vectorCount 生成的向量个数
     * @param latencyMs 调用耗时，毫秒
     * @param tenantId 调用所属租户，可为 null
     */
    public EmbeddingCallEvent(
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs,
            TenantId tenantId) {
        this(model, textLength, estimatedTokens, vectorCount, latencyMs, tenantId, null);
    }

    /**
     * 创建计量事件。带租户与用户归属，来源标识与关联 ID 自动生成。
     *
     * @param model 嵌入模型名称
     * @param textLength 输入文本总长度（字符数）
     * @param estimatedTokens 输入估算 token 数
     * @param vectorCount 生成的向量个数
     * @param latencyMs 调用耗时，毫秒
     * @param tenantId 调用所属租户，可为 null
     * @param userId 发起调用的用户，可为 null
     */
    public EmbeddingCallEvent(
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs,
            TenantId tenantId,
            UserId userId) {
        this(
                model,
                textLength,
                estimatedTokens,
                vectorCount,
                latencyMs,
                Ids.hyphenated(),
                tenantId,
                userId);
    }

    /**
     * 创建计量事件。指定来源标识，关联 ID 自动生成。
     *
     * @param model 嵌入模型名称
     * @param textLength 输入文本总长度（字符数）
     * @param estimatedTokens 输入估算 token 数
     * @param vectorCount 生成的向量个数
     * @param latencyMs 调用耗时，毫秒
     * @param sourceId 来源对象标识，空缺时生成随机 UUID
     * @param tenantId 调用所属租户，可为 null
     * @param userId 发起调用的用户，可为 null
     */
    public EmbeddingCallEvent(
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs,
            String sourceId,
            TenantId tenantId,
            UserId userId) {
        this(
                model,
                textLength,
                estimatedTokens,
                vectorCount,
                latencyMs,
                sourceId,
                tenantId,
                userId,
                CorrelationId.random());
    }

    /**
     * 创建计量事件。全字段构造，来源标识或关联 ID 为空时自动生成。
     *
     * @param model 嵌入模型名称
     * @param textLength 输入文本总长度（字符数）
     * @param estimatedTokens 输入估算 token 数
     * @param vectorCount 生成的向量个数
     * @param latencyMs 调用耗时，毫秒
     * @param sourceId 来源对象标识，空缺时生成随机 UUID
     * @param tenantId 调用所属租户，可为 null
     * @param userId 发起调用的用户，可为 null
     * @param correlationId 链路关联 ID，空缺时随机生成
     */
    public EmbeddingCallEvent(
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs,
            String sourceId,
            TenantId tenantId,
            UserId userId,
            CorrelationId correlationId) {
        this.model = model;
        this.textLength = textLength;
        this.estimatedTokens = estimatedTokens;
        this.vectorCount = vectorCount;
        this.latencyMs = latencyMs;
        this.sourceId =
                sourceId == null || sourceId.isBlank() ? Ids.hyphenated() : sourceId;
        this.tenantId = tenantId;
        this.userId = userId;
        this.correlationId = correlationId == null ? CorrelationId.random() : correlationId;
    }

    /**
     * 返回嵌入模型名称。
     *
     * @return 嵌入模型名称
     */
    public String getModel() {
        return model;
    }

    /**
     * 返回输入文本总长度（字符数）。
     *
     * @return 输入文本总长度（字符数）
     */
    public int getTextLength() {
        return textLength;
    }

    /**
     * 返回输入估算 token 数。
     *
     * @return 输入估算 token 数
     */
    public int getEstimatedTokens() {
        return estimatedTokens;
    }

    /**
     * 返回生成的向量个数。
     *
     * @return 生成的向量个数
     */
    public int getVectorCount() {
        return vectorCount;
    }

    /**
     * 返回调用耗时，毫秒。
     *
     * @return 调用耗时，毫秒
     */
    public long getLatencyMs() {
        return latencyMs;
    }

    /**
     * 返回来源对象标识。
     *
     * @return 来源对象标识
     */
    public String getSourceId() {
        return sourceId;
    }

    /**
     * 返回调用所属租户。
     *
     * @return 调用所属租户
     */
    public TenantId getTenantId() {
        return tenantId;
    }

    /**
     * 返回发起调用的用户。
     *
     * @return 发起调用的用户
     */
    public UserId getUserId() {
        return userId;
    }

    /**
     * 返回链路关联 ID。
     *
     * @return 链路关联 ID
     */
    public CorrelationId getCorrelationId() {
        return correlationId;
    }
}
