package com.shiyu.ai.common.mybatis.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/**
 * 注册 {@link DatabaseInfrastructureProperties} 的配置绑定。
 *
 * <p>注意：这里曾经有一个 {@code DatabaseProviderValidator} Bean，它只是把校验过的 provider 值包一层就
 * 返回，全仓没有任何注入方——属于“看起来被消费、实际只校验”的假开关，已经删掉。校验现在由 properties
 * 自身的 {@code @PostConstruct} 在 Bean 创建时完成。
 */
@AutoConfiguration
@AutoConfigureAfter(AgentDataSourceConfiguration.class)
@AutoConfigureBefore(name = {
        "com.mybatisflex.spring.boot.v4.FlexTransactionAutoConfiguration",
        "org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration"
})
@EnableConfigurationProperties(DatabaseInfrastructureProperties.class)
public class DatabaseInfrastructureConfiguration {

    /**
     * 注册桥接事务管理器为默认 {@code transactionManager}：MyBatis-Flex 自带
     * 管理器不把连接绑定到 Spring 事务同步，{@code @Transactional} 内混用
     * JdbcTemplate 会借第二条连接，H2 单连接池下死锁超时。用户配置先于
     * Flex 自动配置处理，本 bean 存在时 Flex 的管理器自动退让。
     *
     * @param agentDataSource 主数据源
     * @return Spring 与 Flex 共用一条连接的事务管理器
     */
    @Bean(name = "transactionManager")
    @Primary
    @ConditionalOnBean(name = "agentDataSource")
    @ConditionalOnMissingBean(PlatformTransactionManager.class)
    public PlatformTransactionManager transactionManager(
            @Qualifier("agentDataSource") DataSource agentDataSource) {
        return new FlexAwareDataSourceTransactionManager(agentDataSource);
    }
}

