package com.shiyu.ai.conversation.contract.api;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 校验并控制 生成 相关请求是否允许进入处理流程。
 */
public interface GenerationAdmission {
    /**
     * 处理reserve。
     *
     * <p>无默认实现：未装配治理实现时必须显式失败，不得静默放行——静默放行会让生成在无配额
     * 约束下运行，用量随之丢失。调用方（GenerationRunner）会把本异常当作准入失败处理。
     *
     * @param actor 调用方上下文。
     * @param run 运行记录。
     * @param estimatedPromptTokens estimatedPromptTokens 参数。
     */
    default void reserve(ActorContext actor, GenerationRun run, int estimatedPromptTokens) {
        throw new UnsupportedOperationException(
                "GenerationAdmission is not configured: quota reservation requires a governance implementation");
    }

    /**
     * 续期仍在运行的生成配额预留。
     *
     * <p>无默认实现：未装配治理实现时必须显式失败，不得默认返回 true 假装续期成功——
     * 调用方会把 true 当作预留仍有效，静默的默认 true 会让已失联的预留继续占用生成。
     *
     * @param actor 调用方上下文。
     * @param run 运行记录。
     * @return 续期后预留是否仍有效
     */
    default boolean renew(ActorContext actor, GenerationRun run) {
        throw new UnsupportedOperationException(
                "GenerationAdmission is not configured: quota renewal requires a governance implementation");
    }

    /** 返回配额续期回调的间隔，单位为毫秒。 */
    default long renewalIntervalMillis() {
        return 60_000L;
    }

    /**
     * 按生成运行的实际用量结算其配额预留。
     *
     * <p>无默认实现：未装配治理实现时必须显式失败，不得静默丢弃结算——静默丢弃会让已完成
     * 的生成不计量。终态路径的调用方会捕获并记录本异常（见 GenerationPostProcessingService，
     * 结算失败会保留重试），不会因此丢失生成结果本身。
     *
     * @param actor 发起生成的操作主体及租户上下文
     * @param run 携带实际用量的生成运行记录
     */
    default void settle(ActorContext actor, GenerationRun run) {
        throw new UnsupportedOperationException(
                "GenerationAdmission is not configured: quota settlement requires a governance implementation");
    }

    /**
     * 处理release。
     *
     * <p>无默认实现：未装配治理实现时必须显式失败，不得静默丢弃释放——静默丢弃会让预留
     * 泄漏到过期。终态路径的调用方会捕获并记录本异常。
     *
     * @param actor 调用方上下文。
     * @param run 运行记录。
     */
    default void release(ActorContext actor, GenerationRun run) {
        throw new UnsupportedOperationException(
                "GenerationAdmission is not configured: quota release requires a governance implementation");
    }
}
