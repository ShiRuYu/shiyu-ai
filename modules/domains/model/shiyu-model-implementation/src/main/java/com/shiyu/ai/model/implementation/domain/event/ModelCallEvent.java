package com.shiyu.ai.model.implementation.domain.event;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.util.UUID;

/**
 * 一次模型对话调用的计量事件：记录平台、模型、输入/输出 token 与耗时，并携带生成运行、租户、用户、来源与关联标识供用量统计归属。
 */
public class ModelCallEvent {

    /**
     * 实际应答的平台编码。
     */
    private final String platform;
    /**
     * 实际应答的模型名称。
     */
    private final String model;
    /**
     * 输入 token 数。
     */
    private final int promptTokens;
    /**
     * 输出 token 数。
     */
    private final int completionTokens;
    /**
     * 调用耗时，毫秒。
     */
    private final long latencyMs;
    /**
     * 上层生成运行 ID，可为 null。
     */
    private final String generationRunId;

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
     * 创建计量事件。无生成运行与租户信息时使用，来源标识与关联 ID 自动生成。
     *
     * @param platform 平台编码
     * @param model 模型名称
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用耗时，毫秒
     */
    public ModelCallEvent(
            String platform, String model, int promptTokens, int completionTokens, long latencyMs) {
        this(platform, model, promptTokens, completionTokens, latencyMs, null);
    }

    /**
     * 创建计量事件。带生成运行 ID，来源标识与关联 ID 自动生成。
     *
     * @param platform 平台编码
     * @param model 模型名称
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用耗时，毫秒
     * @param generationRunId 上层生成运行 ID，可为 null
     */
    public ModelCallEvent(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            String generationRunId) {
        this(platform, model, promptTokens, completionTokens, latencyMs, generationRunId, null);
    }

    /**
     * 创建计量事件。带生成运行与租户归属，来源标识与关联 ID 自动生成。
     *
     * @param platform 平台编码
     * @param model 模型名称
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用耗时，毫秒
     * @param generationRunId 上层生成运行 ID，可为 null
     * @param sourceId 来源对象标识，空缺时生成随机 UUID
     */
    public ModelCallEvent(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            String generationRunId,
            TenantId tenantId) {
        this(
                platform,
                model,
                promptTokens,
                completionTokens,
                latencyMs,
                generationRunId,
                tenantId,
                null);
    }

    /**
     * 创建计量事件。带生成运行、租户与用户归属，来源标识与关联 ID 自动生成。
     *
     * @param platform 平台编码
     * @param model 模型名称
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用耗时，毫秒
     * @param generationRunId 上层生成运行 ID，可为 null
     * @param sourceId 来源对象标识，空缺时生成随机 UUID
     * @param tenantId 调用所属租户，可为 null
     */
    public ModelCallEvent(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            String generationRunId,
            TenantId tenantId,
            UserId userId) {
        this(
                platform,
                model,
                promptTokens,
                completionTokens,
                latencyMs,
                generationRunId,
                Ids.hyphenated(),
                tenantId,
                userId);
    }

    /**
     * 创建计量事件。指定来源标识，关联 ID 自动生成。
     *
     * @param platform 平台编码
     * @param model 模型名称
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用耗时，毫秒
     * @param generationRunId 上层生成运行 ID，可为 null
     * @param sourceId 来源对象标识，空缺时生成随机 UUID
     * @param tenantId 调用所属租户，可为 null
     * @param userId 发起调用的用户，可为 null
     */
    public ModelCallEvent(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            String generationRunId,
            String sourceId,
            TenantId tenantId,
            UserId userId) {
        this(
                platform,
                model,
                promptTokens,
                completionTokens,
                latencyMs,
                generationRunId,
                sourceId,
                tenantId,
                userId,
                CorrelationId.random());
    }

    /**
     * 创建计量事件。全字段构造，来源标识或关联 ID 为空时自动生成。
     *
     * @param platform 平台编码
     * @param model 模型名称
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param latencyMs 调用耗时，毫秒
     * @param generationRunId 上层生成运行 ID，可为 null
     * @param sourceId 来源对象标识，空缺时生成随机 UUID
     * @param tenantId 调用所属租户，可为 null
     * @param userId 发起调用的用户，可为 null
     * @param correlationId 链路关联 ID，空缺时随机生成
     */
    public ModelCallEvent(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            String generationRunId,
            String sourceId,
            TenantId tenantId,
            UserId userId,
            CorrelationId correlationId) {
        this.platform = platform;
        this.model = model;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.latencyMs = latencyMs;
        this.generationRunId = generationRunId;
        this.sourceId =
                sourceId == null || sourceId.isBlank() ? Ids.hyphenated() : sourceId;
        this.tenantId = tenantId;
        this.userId = userId;
        this.correlationId = correlationId == null ? CorrelationId.random() : correlationId;
    }

    /**
     * 返回平台编码。
     *
     * @return 平台编码
     */
    public String getPlatform() {
        return platform;
    }

    /**
     * 返回模型名称。
     *
     * @return 模型名称
     */
    public String getModel() {
        return model;
    }

    /**
     * 返回输入 token 数。
     *
     * @return 输入 token 数
     */
    public int getPromptTokens() {
        return promptTokens;
    }

    /**
     * 返回输出 token 数。
     *
     * @return 输出 token 数
     */
    public int getCompletionTokens() {
        return completionTokens;
    }

    /**
     * 返回输入与输出 token 合计。
     *
     * @return 输入与输出 token 合计
     */
    public int getTotalTokens() {
        return promptTokens + completionTokens;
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
     * 返回上层生成运行 ID。
     *
     * @return 上层生成运行 ID
     */
    public String getGenerationRunId() {
        return generationRunId;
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
