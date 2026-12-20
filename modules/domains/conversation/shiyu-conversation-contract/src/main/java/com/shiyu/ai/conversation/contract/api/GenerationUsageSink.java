package com.shiyu.ai.conversation.contract.api;

import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

/**
 * 生成用量汇聚端口：生成到达终态后把实际 token 用量交给计量侧记录。
 *
 * <p>完成用量必须带明确的租户与所有者归属；失败用量为 best-effort，接收方可忽略。
 */
public interface GenerationUsageSink {
    /**
     * 记录一次已完成生成的用量（无归属版，禁止直接使用）。
     *
     * <p>无默认实现：用量记录必须带明确的租户与所有者，单参数版无法确定归属，调用它就是
     * 实现缺失，必须显式失败，不得静默丢弃。实现方应实现
     * {@link #completed(GenerationRun, TenantId, UserId)}。
     *
     * @param run 已完成的生成运行记录，携带实际用量
     */
    default void completed(GenerationRun run) {
        throw new UnsupportedOperationException(
                "Generation usage recording requires explicit tenant and owner user;"
                        + " implement completed(run, tenantId, ownerUserId)");
    }

    /**
     * 记录一次已完成生成的用量，并按租户与所有者归属计量。
     *
     * <p>默认委托给单参数版；只实现三参数版的实现方不受影响，未实现任何一版的调用方会
     * 在此显式失败，而不是静默丢用量。
     *
     * @param run 已完成的生成运行记录，携带实际用量
     * @param tenantId 用量归属的租户
     * @param ownerUserId 用量归属的会话所有者
     */
    default void completed(GenerationRun run, TenantId tenantId, UserId ownerUserId) {
        completed(run);
    }

    /**
     * 记录一次失败生成的用量（best-effort，默认忽略）。
     *
     * <p>有意保留的 best-effort 默认：失败生成的用量记录不是强约束，接收方可以忽略。
     * 注意——这意味着未实现本方法的接收方会静默丢弃失败生成的用量；如需强制计量失败
     * 生成的用量，需由接收方显式实现本方法（当前生产接收方 ConversationUsageSink 未
     * 实现本方法，失败用量实际未计量，是否计量失败用量是待定的产品决策，见 P2 汇报）。
     * 调用方不得依赖本方法一定会记录用量。
     *
     * @param run 已失败的生成运行记录
     */
    default void failed(GenerationRun run) {}
}
