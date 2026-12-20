package com.shiyu.ai.agent.implementation.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 扫描 {@code com.shiyu.ai.agent.implementation.persistence.mapper} 下的 MyBatis Mapper 接口并注册为 Bean；
 * {@code proxyBeanMethods = false} 表示本类方法不做 CGLIB 代理。
 */
@Configuration(proxyBeanMethods = false)
@MapperScan("com.shiyu.ai.agent.implementation.persistence.mapper")
public class AgentPersistenceConfiguration {}
