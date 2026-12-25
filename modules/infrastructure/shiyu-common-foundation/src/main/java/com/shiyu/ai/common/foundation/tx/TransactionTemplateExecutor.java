package com.shiyu.ai.common.foundation.tx;

import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.util.Objects;
import java.util.function.Supplier;

import javax.sql.DataSource;

/**
 * 编程式事务执行器：动作成功提交、抛异常回滚并原样上抛，替代手写事务模板样板。
 */
public class TransactionTemplateExecutor {

    /** 底层事务管理器。 */
    private final PlatformTransactionManager transactionManager;

    /**
     * 以指定事务管理器构造执行器。
     *
     * @param transactionManager 底层事务管理器
     */
    public TransactionTemplateExecutor(PlatformTransactionManager transactionManager) {
        this.transactionManager = transactionManager;
    }

    /**
     * 以指定数据源的事务管理器构造执行器，供非容器直构路径使用（测试、嵌入式数据源）：
     * 调用方不再自建 {@code DataSourceTransactionManager}。容器内应注入
     * {@code ShiYuConfig} 注册的执行器 bean，复用默认事务管理器（含 Flex 连接桥接），
     * 不要用本工厂另建管理器绕开它。
     *
     * @param dataSource 事务绑定的数据源，必填
     * @return 基于该数据源事务管理器的执行器
     */
    public static TransactionTemplateExecutor forDataSource(DataSource dataSource) {
        Objects.requireNonNull(dataSource, "dataSource must not be null");
        return new TransactionTemplateExecutor(new DataSourceTransactionManager(dataSource));
    }

    /**
     * 按给定事务定义执行动作：正常返回则提交，抛异常则回滚后原样上抛。
     *
     * @param definition 传播行为、隔离级别等事务定义
     * @param action 事务内执行的动作
     * @return 动作的返回值
     */
    public <T> T execute(TransactionDefinition definition, Supplier<T> action) {
        TransactionStatus status = transactionManager.getTransaction(definition);
        try {
            T result = action.get();
            transactionManager.commit(status);
            return result;
        } catch (Exception ex) {
            transactionManager.rollback(status);
            throw ex;
        }
    }

    /**
     * 事务内执行：已有事务时参与现有事务共用同一条连接，无事务时新建。
     *
     * <p>原为 REQUIRES_NEW，但 H2 嵌入式部署是单连接池，外层事务占着唯一连接时
     * 内层新事务借不到第二条连接必然超时死锁；全仓无调用方依赖独立提交语义，
     * 故改为参与现有事务。
     */
    public <T> T executeNew(Supplier<T> action) {
        DefaultTransactionDefinition def = new DefaultTransactionDefinition();
        def.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return execute(def, action);
    }
}
