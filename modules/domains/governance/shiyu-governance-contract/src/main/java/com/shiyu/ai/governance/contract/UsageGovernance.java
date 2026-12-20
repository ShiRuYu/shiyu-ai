package com.shiyu.ai.governance.contract;

import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

/**
 * 用量记账契约：各域把一次模型/向量调用的用量以事件信封交给治理域落库。
 *
 * <p>实现须校验 actor 与信封的租户、用户一致，并按（租户、sourceType、sourceId）
 * 幂等去重：重复投递不重复记账，也不重复推送实时用量。
 */
public interface UsageGovernance {

    /**
     * 记录一次用量：校验 actor 与信封的租户/用户匹配后落库；LLM 用量未带费用时
     * 按模型价格补算（价格未知则费用为空）；LLM/Embedding 用量首次落库后推送
     * 实时用量，重复投递直接返回、不再推送。
     *
     * @param actor 调用方上下文，租户与用户须与信封一致。
     * @param usage 用量事件信封，含租户、用户、发生时间及 Token/费用等测量值。
     * @return 首次记账返回 {@code RECORDED}，同一来源重复投递返回 {@code DUPLICATE}。
     */
    UsageRecordResult record(ActorContext actor, DomainEventEnvelope<UsageMeasurement> usage);
}
