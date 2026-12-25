package com.shiyu.ai.common.foundation.config;

import com.shiyu.ai.common.foundation.manager.ShutdownManager;
import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;
import com.shiyu.ai.common.foundation.utils.SpringUtils;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * 基础自动配置：绑定 {@link ShiYuProperties}，注册容器静态访问工具与线程池关闭托管，
 * 并按开关装配编程式事务执行器。
 *
 * <p>{@link SpringUtils} 与 {@link ShutdownManager} 所在包不在组合根的组件扫描清单内，
 * 必须在此以 {@code @Bean} 显式注册，否则永远不会进容器（静态取 Bean 与关闭托管均失效）。
 */
@AutoConfiguration
@EnableConfigurationProperties(ShiYuProperties.class)
public class ShiYuConfig {

    /**
     * 注册 Spring 容器静态访问工具。{@link SpringUtils} 继承 Hutool {@code SpringUtil}，
     * 靠其 {@code BeanFactoryPostProcessor} / {@code ApplicationContextAware} 回调把容器
     * 写进静态字段，注册为 Bean 后 {@code SpringUtils.getBean(...)} 等静态方法才可用。
     *
     * <p>方法声明为 {@code static}：{@code BeanFactoryPostProcessor} Bean 会在容器早期
     * 被实例化，静态 {@code @Bean} 方法无需先实例化本配置类，避免配置类被提前初始化
     * 而错过部分 {@code BeanPostProcessor} 处理。
     *
     * @return 静态访问工具实例（仅用于触发容器回调，业务代码走静态方法）
     */
    @Bean
    @ConditionalOnMissingBean(SpringUtils.class)
    public static SpringUtils springUtils() {
        return new SpringUtils();
    }

    /**
     * 注册线程池关闭托管：注入容器内全部 {@link ExecutorService} Bean，
     * 容器销毁时逐个优雅关闭。无此类 Bean 时注入空列表，托管为空操作。
     *
     * @param executorServices 容器内全部线程池 Bean
     * @return 关闭托管组件
     */
    @Bean
    @ConditionalOnMissingBean(ShutdownManager.class)
    public ShutdownManager shutdownManager(List<ExecutorService> executorServices) {
        return new ShutdownManager(executorServices);
    }

    /**
     * 注册编程式事务执行器；仅当 {@code shiyu.tx.enabled=true} 时装配。
     *
     * @param transactionManager 底层事务管理器
     * @return 基于该管理器的事务执行器
     */
    @Bean
    @ConditionalOnBooleanProperty(prefix = "shiyu.tx", name = "enabled", havingValue = true)
    public TransactionTemplateExecutor transactionTemplateExecutor(
            PlatformTransactionManager transactionManager) {
        return new TransactionTemplateExecutor(transactionManager);
    }
}
