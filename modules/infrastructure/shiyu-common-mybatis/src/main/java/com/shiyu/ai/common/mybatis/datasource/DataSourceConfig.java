package com.shiyu.ai.common.mybatis.datasource;

/**
 * 数据源名称常量：目前只有一个数据源 agent，名称与
 * {@code mybatis-flex.datasource.agent} 配置块及 agentDataSource bean 对应。
 */
public final class DataSourceConfig {

    /**
     * 主数据源名称 "agent"，与配置块后缀一致。
     */
    public static final String AGENT = "agent";

    private DataSourceConfig() {
        throw new UnsupportedOperationException(
                "This is a utility class and cannot be instantiated");
    }
}
