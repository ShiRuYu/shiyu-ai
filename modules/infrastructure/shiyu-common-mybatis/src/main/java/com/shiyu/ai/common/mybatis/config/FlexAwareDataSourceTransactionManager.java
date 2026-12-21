package com.shiyu.ai.common.mybatis.config;

import com.mybatisflex.core.transaction.TransactionContext;
import com.mybatisflex.core.transaction.TransactionalManager;

import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicBoolean;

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
 * 也是这条连接。提交/回滚走 Flex 的释放路径完成连接的提交与归还，Spring 侧
 * 只做解绑清理，避免对同一连接重复提交。
 *
 * <p>挂起/恢复（REQUIRES_NEW）同步挂起 Flex XID；但单连接池下内层新事务仍需
 * 第二条连接，调用方不应在 H2 单连接部署下使用 REQUIRES_NEW 嵌套。
 */
public class FlexAwareDataSourceTransactionManager extends DataSourceTransactionManager {

    /**
     * Flex 数据源键候选：配置块名 {@code agent}、bean 名 {@code agentDataSource}
     * 与单数据源默认键 {@code default}。同一连接在多个键下登记，Mapper 无论按
     * 哪个键取都命中同一条；释放时经幂等包装只真正提交/归还一次。
     */
    private static final String[] FLEX_DATA_SOURCE_KEYS = {"agent", "agentDataSource", "default"};

    /** 当前线程的 Flex 事务 XID 栈，与 Spring 事务开启/挂起同步进出。 */
    private final ThreadLocal<Deque<String>> xidStack = ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * 以主数据源构造桥接事务管理器。
     *
     * @param dataSource 主数据源（agentDataSource）
     */
    public FlexAwareDataSourceTransactionManager(DataSource dataSource) {
        super(dataSource);
    }

    /**
     * Spring 侧开启事务绑定连接后，启动 Flex 事务并把同一条连接登记到 Flex
     * 连接持有表，使 Mapper 与 JdbcTemplate 共用一条连接。
     */
    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        ConnectionHolder holder =
                (ConnectionHolder)
                        TransactionSynchronizationManager.getResource(getDataSource());
        Connection connection = holder.getConnection();
        String xid = TransactionalManager.startTransactional();
        Connection shared = sharedConnection(connection);
        for (String key : FLEX_DATA_SOURCE_KEYS) {
            TransactionalManager.hold(xid, key, shared);
        }
        xidStack.get().push(xid);
    }

    /**
     * 经 Flex 释放路径提交并归还共享连接；无 Flex XID 时回退 Spring 提交。
     */
    @Override
    protected void doCommit(org.springframework.transaction.support.DefaultTransactionStatus status) {
        String xid = pollXid();
        if (xid == null) {
            super.doCommit(status);
            return;
        }
        TransactionalManager.commit(xid);
    }

    /**
     * 经 Flex 释放路径回滚并归还共享连接；无 Flex XID 时回退 Spring 回滚。
     */
    @Override
    protected void doRollback(
            org.springframework.transaction.support.DefaultTransactionStatus status) {
        String xid = pollXid();
        if (xid == null) {
            super.doRollback(status);
            return;
        }
        TransactionalManager.rollback(xid);
    }

    /**
     * 挂起 Spring 事务时同步挂起 Flex XID，内层事务使用自己的 XID。
     */
    @Override
    protected Object doSuspend(Object transaction) {
        Object resources = super.doSuspend(transaction);
        String xid = pollXid();
        TransactionContext.release();
        return new SuspendedFlexTransaction(resources, xid);
    }

    /**
     * 恢复 Spring 事务时恢复 Flex XID 上下文。
     */
    @Override
    protected void doResume(Object transaction, Object suspendedResources) {
        SuspendedFlexTransaction suspended = (SuspendedFlexTransaction) suspendedResources;
        super.doResume(transaction, suspended.resources());
        if (suspended.xid() != null) {
            TransactionContext.holdXID(suspended.xid());
            xidStack.get().push(suspended.xid());
        }
    }

    private String pollXid() {
        Deque<String> stack = xidStack.get();
        String xid = stack.poll();
        if (stack.isEmpty()) {
            xidStack.remove();
        }
        return xid;
    }

    /**
     * 包装共享连接：Flex 释放时会对每个登记键各调一次 commit/rollback 与 close，
     * 包装保证底层连接只真正提交/回滚/归还一次，其余调用为空操作。
     */
    private static Connection sharedConnection(Connection connection) {
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicBoolean closed = new AtomicBoolean(false);
        InvocationHandler handler =
                (proxy, method, args) -> {
                    String name = method.getName();
                    if ("commit".equals(name) || "rollback".equals(name)) {
                        if (completed.compareAndSet(false, true)) {
                            invoke(connection, method, args);
                        }
                        return null;
                    }
                    if ("close".equals(name)) {
                        if (closed.compareAndSet(false, true)) {
                            connection.close();
                        }
                        return null;
                    }
                    if ("isClosed".equals(name)) {
                        return closed.get() || connection.isClosed();
                    }
                    if ("unwrap".equals(name)) {
                        Class<?> type = (Class<?>) args[0];
                        if (type.isInstance(proxy)) return proxy;
                        return connection.unwrap(type);
                    }
                    if ("isWrapperFor".equals(name)) {
                        Class<?> type = (Class<?>) args[0];
                        return type.isInstance(proxy) || connection.isWrapperFor(type);
                    }
                    return invoke(connection, method, args);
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

    /** 挂起时保存的 Spring 资源与 Flex XID。 */
    private record SuspendedFlexTransaction(Object resources, String xid) {}
}
