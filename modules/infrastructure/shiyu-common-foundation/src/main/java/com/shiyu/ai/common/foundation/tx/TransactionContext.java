package com.shiyu.ai.common.foundation.tx;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 当前线程事务状态的只读查询门面，委托 Spring 事务同步管理器。
 */
public final class TransactionContext {

    private TransactionContext() {}

    /** 是否存在事务（已开启） */
    public static boolean isTransactionActive() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    /** 是否允许注册同步器 */
    public static boolean isSynchronizationActive() {
        return TransactionSynchronizationManager.isSynchronizationActive();
    }

    /** 当前是否只读事务 */
    public static boolean isReadOnly() {
        return TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    }

    /** 当前事务名称（调试/日志） */
    public static String getTransactionName() {
        return TransactionSynchronizationManager.getCurrentTransactionName();
    }
}
