package com.shiyu.ai.common.mybatis.config;

import com.mybatisflex.core.transaction.TransactionContext;
import com.mybatisflex.core.transaction.TransactionalManager;

import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;

import javax.sql.DataSource;

/**
 * 桥接 Spring 与 MyBatis-Flex 两套事务上下文的事务管理器：同一事务只借一条连接。
 *
 * <p>背景：MyBatis-Flex 自带的 {@code FlexTransactionManager} 只在 Flex 的
 * {@code TransactionContext} 里持有 XID，连接由 {@code FlexDataSource} 按 XID
 * 持有，并不绑定到 Spring 的 {@code TransactionSynchronizationManager}。于是
 * {@code @Transactional} 方法内再用 {@code JdbcTemplate}（如文档登记时
 * {@code JdbcStorageMetadataStore.findObjectByKey}）会去连接池借第二条连接；
 * H2 嵌入式库为单连接池时必然等到连接超时，表现为导入死锁。
 *
 * <p>本管理器以 {@link DataSourceTransactionManager} 为底座（连接绑定到 Spring
 * 事务同步，{@code JdbcTemplate} 直接复用），开启事务时同时启动 Flex 事务并把
 * 同一条连接登记到 Flex 的连接持有表，Mapper 经 {@code FlexDataSource} 取到的
 * 也是这条连接。
 *
 * <p>提交/回滚只完成底层连接的 commit/rollback，不立即释放 Flex XID、也不关闭
 * 连接：Spring 在 {@code doCommit} 之后才触发 {@code afterCommit}/
 * {@code afterCompletion} 回调，最后才走 {@code doCleanupAfterCompletion} 解绑。
 * 若提交时就经 Flex 释放路径把连接 close 归还连接池，回调里用
 * {@code JdbcTemplate}（outbox relay、事务钩子）复用的仍是已绑定的 holder，
 * 拿到的是已关闭连接直接抛 SQLException。把 Flex 释放与连接归还推迟到
 * {@code doCleanupAfterCompletion}，回调期间 JdbcTemplate 与 Mapper 都还能用
 * 这条已提交的连接；回调里写入的数据由 Spring 清理时恢复 autoCommit 一并提交，
 * 与原生 {@link DataSourceTransactionManager} 的语义一致。
 *
 * <p>挂起/恢复（REQUIRES_NEW）同步挂起 Flex XID；但单连接池下内层新事务仍需
 * 第二条连接，调用方不应在 H2 单连接部署下使用 REQUIRES_NEW 嵌套。NESTED
 * 传播走同一连接的 savepoint（已启用嵌套事务支持），savepoint 回滚只回滚到
 * 保存点，不误判为整事务完成。
 */
@Slf4j
public class FlexAwareDataSourceTransactionManager extends DataSourceTransactionManager {

    /**
     * Flex 数据源键候选：配置块名 {@code agent}、bean 名 {@code agentDataSource}
     * 与单数据源默认键 {@code default}。同一连接在多个键下登记，Mapper 无论按
     * 哪个键取都命中同一条；释放时经幂等包装只真正提交/回滚一次。
     */
    private static final String[] FLEX_DATA_SOURCE_KEYS = {"agent", "agentDataSource", "default"};

    /**
     * 事务对象到桥接状态的映射。事务对象由 Spring 每次 {@code getTransaction}
     * 新建、只在本线程的事务生命周期内使用，以身份为键避免 equals 误判；
     * 清理时移除，挂起期间保留（恢复后还要继续用同一状态）。
     */
    private final Map<Object, FlexTransactionState> statesByTransaction =
            Collections.synchronizedMap(new IdentityHashMap<>());

    /**
     * 以主数据源构造桥接事务管理器。
     *
     * @param dataSource 主数据源（agentDataSource）
     */
    public FlexAwareDataSourceTransactionManager(DataSource dataSource) {
        super(dataSource);
        // 同一连接支持 savepoint，允许 PROPAGATION_NESTED；不开启时 Spring 直接
        // 抛 NestedTransactionNotSupportedException，嵌套事务无从使用。
        setNestedTransactionAllowed(true);
    }

    /**
     * Spring 侧开启事务绑定连接后，启动 Flex 事务并把同一条连接登记到 Flex
     * 连接持有表，使 Mapper 与 JdbcTemplate 共用一条连接。
     *
     * <p>Flex 侧任一步失败都必须回滚清理：Spring 在 doBegin 抛错时不会调用
     * doCleanupAfterCompletion（只恢复被挂起的外层事务），不清理就会留下已绑定
     * 的 holder、未归还的连接与残留的 Flex XID，污染本线程后续所有事务。
     */
    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        try {
            ConnectionHolder holder =
                    (ConnectionHolder)
                            TransactionSynchronizationManager.getResource(getDataSource());
            if (holder == null || holder.getConnection() == null) {
                throw new IllegalStateException(
                        "Spring transaction began without a bound connection holder");
            }
            FlexTransactionState state = new FlexTransactionState(holder.getConnection());
            statesByTransaction.put(transaction, state);
            state.xid = beginFlexTransaction(state.sharedConnection);
        } catch (RuntimeException | Error failure) {
            try {
                doCleanupAfterCompletion(transaction);
            } catch (RuntimeException | Error cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /**
     * 启动 Flex 事务并把共享连接登记到各数据源键下。中途失败时先回滚释放已
     * 启动的 Flex 事务（清 XID 与已登记的持有表），再把失败抛给 doBegin 做
     * Spring 侧清理，避免 XID 残留在本线程。
     *
     * @param sharedConnection 登记给 Flex 的共享连接代理
     * @return Flex 事务 XID
     */
    protected String beginFlexTransaction(Connection sharedConnection) {
        String xid = null;
        try {
            xid = TransactionalManager.startTransactional();
            for (String key : FLEX_DATA_SOURCE_KEYS) {
                TransactionalManager.hold(xid, key, sharedConnection);
            }
            return xid;
        } catch (RuntimeException | Error failure) {
            if (xid != null) {
                TransactionalManager.rollback(xid);
            }
            throw failure;
        }
    }

    /**
     * 只提交底层连接，不释放 Flex XID、不归还连接——两者推迟到
     * {@link #doCleanupAfterCompletion}，保证 afterCommit 回调里连接仍可用。
     * 无桥接状态时（事务非本管理器开启）回退 Spring 提交。
     */
    @Override
    protected void doCommit(DefaultTransactionStatus status) {
        FlexTransactionState state = statesByTransaction.get(status.getTransaction());
        if (state == null) {
            super.doCommit(status);
            return;
        }
        try {
            state.complete(true);
        } catch (SQLException failure) {
            throw new TransactionSystemException("Could not commit JDBC transaction", failure);
        }
    }

    /**
     * 只回滚底层连接，Flex 释放与连接归还同样推迟到清理阶段，
     * 使 afterCompletion 回调里连接仍可用。无桥接状态时回退 Spring 回滚。
     */
    @Override
    protected void doRollback(DefaultTransactionStatus status) {
        FlexTransactionState state = statesByTransaction.get(status.getTransaction());
        if (state == null) {
            super.doRollback(status);
            return;
        }
        try {
            state.complete(false);
        } catch (SQLException failure) {
            throw new TransactionSystemException("Could not rollback JDBC transaction", failure);
        }
    }

    /**
     * 事务清理：先释放 Flex 侧（清 XID 与连接持有表，代理的 commit/rollback/
     * close 均为幂等空操作，不会重复提交或提前关连接），再由 Spring 解绑
     * holder、恢复 autoCommit 并把连接归还连接池。
     */
    @Override
    protected void doCleanupAfterCompletion(Object transaction) {
        FlexTransactionState state = statesByTransaction.remove(transaction);
        try {
            if (state != null) {
                state.releaseFlex();
            }
        } finally {
            super.doCleanupAfterCompletion(transaction);
        }
    }

    /**
     * 挂起 Spring 事务时同步挂起 Flex XID，内层事务使用自己的 XID。
     * 只清本事务的 XID，不误清其他路径绑定的 Flex 上下文。
     */
    @Override
    protected Object doSuspend(Object transaction) {
        Object resources = super.doSuspend(transaction);
        FlexTransactionState state = statesByTransaction.get(transaction);
        if (state != null && state.xid != null && state.xid.equals(TransactionContext.getXID())) {
            TransactionContext.release();
        }
        return new SuspendedFlexTransaction(resources, state);
    }

    /** 恢复 Spring 事务时恢复 Flex XID 上下文。 */
    @Override
    protected void doResume(Object transaction, Object suspendedResources) {
        SuspendedFlexTransaction suspended = (SuspendedFlexTransaction) suspendedResources;
        super.doResume(transaction, suspended.resources());
        if (suspended.state() != null && suspended.state().xid != null) {
            TransactionContext.holdXID(suspended.state().xid);
        }
    }

    /** 挂起时保存的 Spring 资源与桥接状态。 */
    private record SuspendedFlexTransaction(Object resources, FlexTransactionState state) {}

    /**
     * 一次桥接事务的状态：底层连接、登记给 Flex 的共享代理、Flex XID 与完成
     * 标记。完成标记保证底层连接只真正 commit/rollback 一次——Flex 释放会对
     * 每个登记键各调一次，Spring 提交与 Flex 释放也会各走一遍。
     */
    private static final class FlexTransactionState {

        private final Connection connection;
        private final Connection sharedConnection;
        private String xid;
        private boolean completed;
        private boolean committed;
        private boolean flexReleased;

        private FlexTransactionState(Connection connection) {
            this.connection = connection;
            this.sharedConnection = sharedConnection(this);
        }

        /**
         * 完成底层事务（提交或回滚），重复调用为空操作。失败时不置完成标记，
         * 清理阶段还能再尝试回滚丢弃。
         */
        private synchronized void complete(boolean commit) throws SQLException {
            if (completed) {
                return;
            }
            if (commit) {
                connection.commit();
            } else {
                connection.rollback();
            }
            completed = true;
            committed = commit;
        }

        /**
         * 释放 Flex 侧登记：未完成的事务先回滚丢弃（否则 Spring 清理恢复
         * autoCommit 时会把残留写入误提交），再按结果走 Flex 的 commit/rollback
         * 释放路径清 XID 与持有表。代理的 commit/rollback 已幂等、close 为
         * 空操作，真正的连接归还由随后的 Spring 清理完成。
         */
        private synchronized void releaseFlex() {
            if (flexReleased) {
                return;
            }
            flexReleased = true;
            if (!completed) {
                try {
                    complete(false);
                } catch (SQLException failure) {
                    log.warn("Rollback of unfinished Flex-bridged transaction failed", failure);
                }
            }
            if (xid == null) {
                return;
            }
            if (committed) {
                TransactionalManager.commit(xid);
            } else {
                TransactionalManager.rollback(xid);
            }
        }
    }

    /**
     * 包装共享连接登记给 Flex：无参 commit/rollback 只真正执行一次；
     * {@code rollback(savepoint)} 每次都透传且不置完成标记——它只是回滚到
     * 保存点，之后整事务的 commit 仍须真正落库；close 为空操作，连接归还
     * 由 Spring 清理统一完成，避免 afterCommit 回调拿到已关闭连接。
     */
    private static Connection sharedConnection(FlexTransactionState state) {
        InvocationHandler handler =
                (proxy, method, args) -> {
                    String name = method.getName();
                    switch (name) {
                        case "commit" -> {
                            state.complete(true);
                            return null;
                        }
                        case "rollback" -> {
                            if (args == null || args.length == 0) {
                                state.complete(false);
                            } else {
                                // savepoint 回滚不代表整事务完成，必须透传且不置标记。
                                state.connection.rollback((java.sql.Savepoint) args[0]);
                            }
                            return null;
                        }
                        case "close" -> {
                            // 推迟到 Spring 清理归还，见类注释。
                            return null;
                        }
                        case "isClosed" -> {
                            return state.connection.isClosed();
                        }
                        case "unwrap" -> {
                            Class<?> type = (Class<?>) args[0];
                            if (type.isInstance(proxy)) return proxy;
                            return state.connection.unwrap(type);
                        }
                        case "isWrapperFor" -> {
                            Class<?> type = (Class<?>) args[0];
                            return type.isInstance(proxy) || state.connection.isWrapperFor(type);
                        }
                        case "equals" -> {
                            return proxy == args[0];
                        }
                        case "hashCode" -> {
                            return System.identityHashCode(proxy);
                        }
                        case "toString" -> {
                            return "FlexSharedConnection[" + state.connection + "]";
                        }
                        default -> {
                            return invoke(state.connection, method, args);
                        }
                    }
                };
        return (Connection)
                Proxy.newProxyInstance(
                        FlexAwareDataSourceTransactionManager.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        handler);
    }

    private static Object invoke(Connection connection, Method method, Object[] args)
            throws Throwable {
        try {
            return method.invoke(connection, args);
        } catch (InvocationTargetException exception) {
            throw exception.getCause();
        }
    }
}
