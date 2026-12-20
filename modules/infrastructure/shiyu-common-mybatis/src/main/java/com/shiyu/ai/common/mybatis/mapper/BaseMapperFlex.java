package com.shiyu.ai.common.mybatis.mapper;

import com.mybatisflex.core.BaseMapper;

/**
 * 项目 Mapper 统一父接口：直接继承 MyBatis-Flex BaseMapper 获得单表 CRUD，
 * 本身不加方法；各业务 Mapper 继承它以统一约定、留扩展点。
 *
 * @param <T> 实体（DO）类型，对应一张表
 */
public interface BaseMapperFlex<T> extends BaseMapper<T> {}
