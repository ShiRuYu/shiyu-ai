package com.shiyu.ai.iam.implementation.config;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * IAM 持久化装配：扫描 persistence.mapper 包下的 MyBatis Mapper
 * 接口并注册为 Bean。proxyBeanMethods 关闭，本类不声明其他 Bean。
 */
@Configuration(proxyBeanMethods = false)
@MapperScan("com.shiyu.ai.iam.implementation.persistence.mapper")
public class IamPersistenceConfiguration {}
