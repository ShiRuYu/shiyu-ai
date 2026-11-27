package com.shiyu.ai.composition.database;

import java.sql.Connection;

/** JDBC 连接上的小事务工具：失败回滚、恢复 autoCommit。 */
final class SqlTransactions {

    private SqlTransactions() {}

    /** 在一次独立事务里执行 {@code action}；失败回滚并恢复连接原有的 autoCommit 状态。 */
    static void runInTransaction(Connection connection, SqlAction action) throws Exception {
        boolean originalAutoCommit = connection.getAutoCommit();
        try {
            connection.setAutoCommit(false);
            action.run();
            connection.commit();
        } catch (Exception failure) {
            rollbackQuietly(connection, failure);
            throw failure;
        } finally {
            if (!connection.isClosed()) {
                connection.setAutoCommit(originalAutoCommit);
            }
        }
    }

    /** 回滚当前事务；回滚本身失败时作为 suppressed 异常挂到原异常上，不掩盖原错误。 */
    static void rollbackQuietly(Connection connection, Exception failure) {
        try {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
        } catch (Exception rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    /** 允许抛受检异常的无参操作。 */
    @FunctionalInterface
    interface SqlAction {
        void run() throws Exception;
    }
}
