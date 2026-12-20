package com.shiyu.ai.common.foundation.tx;

/**
 * 事务生命周期钩子：各阶段默认空实现，实现类只覆写关心的阶段，
 * 经 {@link TransactionHookExecutor#register(TransactionHook, boolean)} 注册到当前事务。
 */
public interface TransactionHook {

    /** 事务提交前回调；在此抛异常可阻止提交。 */
    default void beforeCommit() {}

    /** 事务成功提交后回调，适合发消息、清缓存等提交后动作。 */
    default void afterCommit() {}

    /** 事务回滚后回调。 */
    default void afterRollback() {}

    /** 事务结束（提交或回滚）后必达的收尾回调，在 afterCommit/afterRollback 之后。 */
    default void afterCompletion() {}
}
