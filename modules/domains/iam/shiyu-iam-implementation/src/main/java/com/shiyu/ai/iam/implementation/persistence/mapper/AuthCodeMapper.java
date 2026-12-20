package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.AuthCodeDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * 权限码表 {@code auth_auth_code} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 仅继承 BaseMapperFlex 的通用增删改查；按租户可用范围、按角色持有等条件查询由仓储层拼 QueryWrapper 完成。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AuthCodeMapper extends BaseMapperFlex<AuthCodeDO> {}
