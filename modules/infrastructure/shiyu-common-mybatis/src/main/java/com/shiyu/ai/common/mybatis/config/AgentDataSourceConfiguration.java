package com.shiyu.ai.common.mybatis.config;

import com.zaxxer.hikari.HikariDataSource;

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
        DataSource dataSource = agentDataSourceProperties.initializeDataSourceBuilder().build();
        tightenEmbeddedH2Pool(dataSource, agentDataSourceProperties.getUrl());
        return dataSource;
    }

    /**
     * H2 嵌入式文件库收紧为单连接池：MVStore 本就是单写者存储，多连接并发事务只会在
     * 后台写线程与各事务之间争抢同一文件；魔搭 /mnt/workspace 疑似网络文件系统，
     * 全新数据目录首次文档导入（大 BLOB 发布与用量/审计小写并发）即报
     * MVStoreException Map entry table.225。池大小 1 把全部读写串行化，消除并发写
     * 路径；等待超时放宽到 60 秒，避免长发布事务期间其他请求误报连接超时。
     * 可用环境变量 SHIYU_H2_POOL_SIZE 覆盖（本地盘确有并发需求时）。
     *
     * @param dataSource 已构建的数据源，非 Hikari 时不处理
     * @param url 数据源 JDBC URL，仅 jdbc:h2: 时收紧
     */
    static void tightenEmbeddedH2Pool(DataSource dataSource, String url) {
        if (!(dataSource instanceof HikariDataSource hikari)) return;
        if (url == null || !url.startsWith("jdbc:h2:")) return;
        int poolSize = h2PoolSize();
        hikari.setMaximumPoolSize(poolSize);
        hikari.setMinimumIdle(poolSize);
        hikari.setConnectionTimeout(60_000);
    }

    private static int h2PoolSize() {
        String configured = System.getenv("SHIYU_H2_POOL_SIZE");
        if (configured == null || configured.isBlank()) return 1;
        try {
            return Math.max(1, Integer.parseInt(configured.trim()));
        } catch (NumberFormatException exception) {
            return 1;
        }
    }
}
