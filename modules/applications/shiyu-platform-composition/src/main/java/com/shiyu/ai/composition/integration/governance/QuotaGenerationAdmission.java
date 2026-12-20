package com.shiyu.ai.composition.integration.governance;

import com.shiyu.ai.conversation.contract.api.GenerationAdmission;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.implementation.application.GenerationAdmissionException;
import com.shiyu.ai.governance.contract.QuotaDecision;
import com.shiyu.ai.governance.contract.QuotaGovernance;
import com.shiyu.ai.governance.contract.QuotaRequest;
import com.shiyu.ai.governance.contract.QuotaUsage;
import com.shiyu.ai.kernel.context.ActorContext;

import org.springframework.stereotype.Component;

/**
 * 生成前的配额准入适配：把 Conversation 的预留、续期、结算与释放调用转译为治理层配额操作；
 * 预留只按预估 prompt token 申请，治理层拒绝时抛 GenerationAdmissionException 阻止生成。
 */
@Component
public class QuotaGenerationAdmission implements GenerationAdmission {
    /**
     * 治理层配额契约。
     */
    private final QuotaGovernance quota;

    /**
     * 注入治理层配额契约。
     *
     * @param quota 配额预留、续期、结算与释放的治理入口。
     */
    public QuotaGenerationAdmission(QuotaGovernance quota) {
        this.quota = quota;
    }

    /**
     * 按预估 prompt token（负数按 0）以生成 id 为键向治理层预留配额；被拒绝时抛
     * GenerationAdmissionException 并携带治理层错误码。
     *
     * @param actor 配额归属的租户与用户上下文。
     * @param run 本次生成，其 id 作为预留键。
     * @param estimatedPromptTokens 预估 prompt token 数。
     */
    @Override
    public void reserve(ActorContext actor, GenerationRun run, int estimatedPromptTokens) {
        QuotaDecision decision =
                quota.reserve(
                        actor,
                        new QuotaRequest(Math.max(0, estimatedPromptTokens), 0),
                        run.id());
        if (!decision.allowed()) throw new GenerationAdmissionException(decision.errorCode());
    }

    /**
     * 按生成标识续期治理层配额预留，使长时间生成继续占用已获准的额度。
     *
     * @param actor 配额预留所属租户及用户上下文
     * @param run 需要延长配额预留有效期的生成
     * @return 配额预留仍有效且续期成功时为 true
     */
    @Override
    public boolean renew(ActorContext actor, GenerationRun run) {
        return quota.renew(actor, run.id());
    }

    @Override
    public long renewalIntervalMillis() {
        return quota.reservationRenewalIntervalMillis();
    }

    @Override
    public void settle(ActorContext actor, GenerationRun run) {
        quota.settle(
                actor,
                run.id(),
                new QuotaUsage(safe(run.promptTokens()), safe(run.completionTokens())));
    }

    /**
     * 释放该生成 id 对应的配额预留，供生成放弃或未实际消耗时调用。
     *
     * @param actor 配额归属的租户与用户上下文。
     * @param run 待释放预留的生成，其 id 为预留键。
     */
    @Override
    public void release(ActorContext actor, GenerationRun run) {
        quota.release(actor, run.id());
    }

    private static int safe(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, value));
    }

}
