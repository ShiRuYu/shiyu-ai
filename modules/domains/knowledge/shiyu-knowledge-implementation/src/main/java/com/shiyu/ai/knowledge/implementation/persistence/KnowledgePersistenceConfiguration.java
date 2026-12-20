package com.shiyu.ai.knowledge.implementation.persistence;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;


/**
 * 知识域持久化装配：扫描 persistence.mapper 包，注册全部 MyBatis 映射器。
 */
@Configuration
@MapperScan("com.shiyu.ai.knowledge.implementation.persistence.mapper")
public class KnowledgePersistenceConfiguration {}
