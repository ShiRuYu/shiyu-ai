package com.shiyu.ai.model.implementation.infrastructure.gateway.model;

import java.util.List;

/**
 * 租户级模型路由策略：按顺序尝试候选模型，失败按策略切换。
 * 构造时归一化：候选去空去空白且至少一个、timeoutMs 钳制到 [默认 30s, 300s]、
 * maxTokens 钳制到 [默认 16000, 128000]。
 *
 * @param id 策略标识，必填非空
 * @param tenantId 所属租户，必须为正
 * @param name 策略名称，必填非空
 * @param orderedModels 候选模型有序列表，排前优先
 * @param timeoutMs 单次尝试超时毫秒数
 * @param fallbackOnError 出错时是否切换到下一个候选模型
 * @param maxTokens 单次调用 token 上限
 */
public record ModelRoutePolicy(
        String id,
        long tenantId,
        String name,
        List<String> orderedModels,
        int timeoutMs,
        boolean fallbackOnError,
        long maxTokens) {
    public ModelRoutePolicy {
        if (id == null || id.isBlank() || tenantId <= 0 || name == null || name.isBlank())
            throw new IllegalArgumentException("route identity is required");
        orderedModels =
                orderedModels == null
                        ? List.of()
                        : orderedModels.stream()
                                .filter(model -> model != null && !model.isBlank())
                                .map(String::trim)
                                .toList();
        if (orderedModels.isEmpty())
            throw new IllegalArgumentException("at least one model is required");
        timeoutMs = timeoutMs <= 0 ? 30_000 : Math.min(timeoutMs, 300_000);
        maxTokens = maxTokens <= 0 ? 16_000 : Math.min(maxTokens, 128_000);
    }
}
