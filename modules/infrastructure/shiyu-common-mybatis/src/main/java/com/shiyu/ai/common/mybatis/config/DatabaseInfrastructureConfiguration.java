package com.shiyu.ai.common.mybatis.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 注册 {@link DatabaseInfrastructureProperties} 的配置绑定。
 *
 * <p>注意：这里曾经有一个 {@code DatabaseProviderValidator} Bean，它只是把校验过的 provider 值包一层就
 * 返回，全仓没有任何注入方——属于“看起来被消费、实际只校验”的假开关，已经删掉。校验现在由 properties
 * 自身的 {@code @PostConstruct} 在 Bean 创建时完成。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DatabaseInfrastructureProperties.class)
public class DatabaseInfrastructureConfiguration {}

