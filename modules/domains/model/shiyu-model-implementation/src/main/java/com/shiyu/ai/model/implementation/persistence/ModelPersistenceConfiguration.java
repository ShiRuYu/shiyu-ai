package com.shiyu.ai.model.implementation.persistence;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 模型域持久化装配：扫描 persistence.mapper 包下的 MyBatis Mapper。
 */
@Configuration
@MapperScan("com.shiyu.ai.model.implementation.persistence.mapper")
public class ModelPersistenceConfiguration {}
