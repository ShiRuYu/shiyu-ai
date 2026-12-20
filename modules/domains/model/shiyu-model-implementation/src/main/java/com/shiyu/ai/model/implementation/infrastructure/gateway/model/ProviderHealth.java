package com.shiyu.ai.model.implementation.infrastructure.gateway.model;

import java.time.Instant;

/**
 * 平台模型的健康快照：路由避开不健康候选、运维查看故障的依据。
 *
 * @param provider 平台编码
 * @param model 模型标识
 * @param healthy 当前是否健康
 * @param consecutiveFailures 连续失败次数，成功后清零
 * @param checkedAt 最近一次检查/状态变更时间
 * @param message 最近一次失败原因说明，健康时可空
 */
public record ProviderHealth(
        String provider,
        String model,
        boolean healthy,
        int consecutiveFailures,
        Instant checkedAt,
        String message) {}
