package com.shiyu.ai.common.foundation.config;

import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * 基础自动配置：绑定 {@link ShiYuProperties}，并按开关装配编程式事务执行器。
 */
@AutoConfiguration
@EnableConfigurationProperties(ShiYuProperties.class)
public class ShiYuConfig {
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
