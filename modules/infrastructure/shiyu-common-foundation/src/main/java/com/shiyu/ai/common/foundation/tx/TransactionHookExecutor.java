package com.shiyu.ai.common.foundation.tx;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;

/**
 * 把 {@link TransactionHook} 适配为 Spring 事务同步器并注册到当前事务。
 *
 * <p>无活动事务时严格模式抛错，降级模式立即执行 afterCommit 与 afterCompletion。
 */
public final class TransactionHookExecutor {

    private TransactionHookExecutor() {}

    /**
     * 注册事务钩子（框架级入口）
     *
     * @param hook 事务钩子
     * @param fallbackWithoutTx 无事务是否立即执行
     */
    public static void register(TransactionHook hook, boolean fallbackWithoutTx) {
        Objects.requireNonNull(hook, "TransactionHook must not be null");

        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            if (fallbackWithoutTx) {
                // 高可用降级：无事务直接执行
                hook.afterCommit();
                hook.afterCompletion();
                return;
            }
            throw new IllegalStateException("No active transaction for TransactionHook");
        }

        TransactionSynchronizationManager.registerSynchronization(
                new InternalSynchronization(hook));
    }

    /** 默认：无事务不执行（严格模式） */
    public static void register(TransactionHook hook) {
        register(hook, false);
    }

    /**
     * 钩子到 Spring 同步器的适配：提交前/提交后直通，回滚时先 afterRollback 再 afterCompletion。
     */
    private static final class InternalSynchronization implements TransactionSynchronization {

        /** 待转发的事务钩子。 */
        private final TransactionHook hook;

        private InternalSynchronization(TransactionHook hook) {
            this.hook = hook;
        }

        /**
         * 提交前转发到钩子（忽略只读标志）。
         *
         * @param readOnly 当前事务是否只读
         */
        @Override
        public void beforeCommit(boolean readOnly) {
            hook.beforeCommit();
        }

        /** 提交成功后转发到钩子。 */
        @Override
        public void afterCommit() {
            hook.afterCommit();
        }

        /**
         * 事务结束时转发：回滚先触发 afterRollback，随后必触发 afterCompletion。
         *
         * @param status 事务完成状态，STATUS_ROLLED_BACK 表示已回滚
         */
        @Override
        public void afterCompletion(int status) {
            if (status == STATUS_ROLLED_BACK) {
                hook.afterRollback();
            }
            hook.afterCompletion();
        }
    }
}
