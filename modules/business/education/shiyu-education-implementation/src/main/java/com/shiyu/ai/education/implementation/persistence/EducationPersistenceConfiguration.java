package com.shiyu.ai.education.implementation.persistence;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Configuration;

/**
 * 扫描 {@code persistence.mapper} 包并注册其中全部 MyBatis Mapper 接口。
 * 本类不声明 Bean；各 Mapper 以 {@code @UseDataSource("agent")} 指定数据源。
 */
@Configuration
@MapperScan("com.shiyu.ai.education.implementation.persistence.mapper")
public class EducationPersistenceConfiguration {}
