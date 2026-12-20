package com.shiyu.ai.governance.implementation.usage.persistence;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 用量持久化装配：扫描 usage 的 mapper 包注册 MyBatis 映射器。
 * 具体数据源由各 mapper 上的 {@code @UseDataSource("agent")} 指定。
 */
@Configuration
@MapperScan("com.shiyu.ai.governance.implementation.usage.persistence.mapper")
public class UsagePersistenceConfiguration {}
