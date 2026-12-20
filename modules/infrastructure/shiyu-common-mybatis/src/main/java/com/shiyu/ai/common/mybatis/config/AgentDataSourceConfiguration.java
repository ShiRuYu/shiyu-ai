package com.shiyu.ai.common.mybatis.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;

/**
 * 装配主数据源 {@code agentDataSource}：绑定 {@code mybatis-flex.datasource.agent}
 * 配置并以 {@code @Primary} 供 MyBatis-Flex 使用；已有同名 bean 时整类不装配。
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnMissingBean(name = "agentDataSource")
public class AgentDataSourceConfiguration {

    /**
     * 创建绑定 {@code mybatis-flex.datasource.agent} 的数据源属性对象，
     * url、用户名、驱动等具体值由激活 profile 的 yml 提供。
     *
     * @return 待绑定配置的数据源属性
     */
    @Bean
    @ConfigurationProperties(prefix = "mybatis-flex.datasource.agent")
    public DataSourceProperties agentDataSourceProperties() {
        return new DataSourceProperties();
    }

    /**
     * 用绑定后的属性构建数据源，注册为 {@code @Primary} 的 agentDataSource。
     *
     * @param agentDataSourceProperties 已绑定 agent 配置块的数据源属性
     * @return 主数据源
     */
    @Bean(name = "agentDataSource")
    @Primary
    public DataSource agentDataSource(DataSourceProperties agentDataSourceProperties) {
        return agentDataSourceProperties.initializeDataSourceBuilder().build();
    }
}
