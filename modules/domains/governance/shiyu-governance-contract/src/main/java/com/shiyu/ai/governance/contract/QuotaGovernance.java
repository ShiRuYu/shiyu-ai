package com.shiyu.ai.governance.contract;

import com.shiyu.ai.kernel.context.ActorContext;

/**
 * 定义配额预留、续期、结算和释放的协作边界。
 */
public interface QuotaGovernance {

    /**
     * 为请求预留所需配额。
     *
     * @param actor 请求配额的主体及租户上下文
     * @param request 请求预留的配额
     * @return 是否允许请求及其配额预留标识
     */
    QuotaDecision reserve(ActorContext actor, QuotaRequest request);

    /**
     * 通过租户内稳定的业务引用预留配额；相同引用重试时，返回仍然有效的既有预留。
     *
     * <p>抽象方法：引用版预留是配额幂等的关键路径，实现方必须显式实现，不得回落到无引用版
     * （回落会丢失引用去重语义，同一业务重试将重复建预留）。
     *
     * @param actor 请求配额的主体及租户上下文
     * @param request 请求预留的配额
     * @param referenceKey 稳定业务引用，例如生成运行标识
     * @return 既有或新建预留对应的准入决策
     */
    QuotaDecision reserve(ActorContext actor, QuotaRequest request, String referenceKey);

    /**
     * 为仍在执行的业务续期配额预留。
     *
     * <p>抽象方法：实现方必须显式实现。返回 false 只能表示“预留已不存在或已过期”，
     * 不得用默认 false 代替未实现——调用方会把 false 当作续期失败处理，
     * 静默的默认 false 会让长任务在配额仍有效时被误判为失联。
     *
     * @param actor 续期配额的主体及租户上下文
     * @param referenceKey 预留配额时使用的稳定业务引用
     * @return 是否成功续期有效预留
     */
    boolean renew(ActorContext actor, String referenceKey);

    /**
     * 返回配置的配额预留续期间隔，单位为毫秒。
     *
     * <p>抽象方法：续期间隔必须与实现方自身的预留 TTL 配套（例如 TTL 的三分之一），
     * 不得使用与 TTL 无关的固定默认值——间隔与 TTL 脱节时，续期可能永远赶不上过期。
     */
    long reservationRenewalIntervalMillis();

    /**
     * 按数字标识结算配额预留。
     *
     * @param actor 结算配额的主体及租户上下文
     * @param reservationId 配额预留标识
     * @param usage 本次需要计量的实际用量
     */
    void settle(ActorContext actor, long reservationId, QuotaUsage usage);

    /**
     * 按租户内稳定的业务引用结算配额预留。实现可接受预留过期后的迟到结算，
     * 确保已完成的业务仍可计量；重复结算不得重复累计用量。
     *
     * <p>抽象方法：引用版结算是生成终态计量的关键路径，实现方必须显式实现；
     * 不支持引用版结算的实现方应在启动时就明确拒绝装配，而不是在运行时抛
     * UnsupportedOperationException 让已完成的业务丢计量。
     *
     * @param actor 结算配额的主体及租户上下文
     * @param referenceKey 预留配额时使用的稳定业务引用
     * @param usage 本次需要计量的实际用量
     */
    void settle(ActorContext actor, String referenceKey, QuotaUsage usage);

    /**
     * 按数字标识释放配额预留。
     *
     * @param actor 释放配额的主体及租户上下文
     * @param reservationId 配额预留标识
     */
    void release(ActorContext actor, long reservationId);

    /**
     * 按租户内稳定的业务引用释放配额预留。
     *
     * <p>抽象方法：与引用版结算相同，实现方必须显式实现；不支持时应在启动时明确拒绝装配，
     * 而不是在运行时抛 UnsupportedOperationException 让预留泄漏到过期。
     *
     * @param actor 释放配额的主体及租户上下文
     * @param referenceKey 预留配额时使用的稳定业务引用
     */
    void release(ActorContext actor, String referenceKey);
}
