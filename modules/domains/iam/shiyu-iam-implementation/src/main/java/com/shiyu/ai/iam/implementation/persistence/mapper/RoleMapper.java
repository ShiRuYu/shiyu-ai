package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * 角色表 {@code auth_role} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 仅继承 BaseMapperFlex 的通用增删改查；按租户与状态过滤、与用户-角色关系联表查询由仓储层拼 QueryWrapper 完成。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface RoleMapper extends BaseMapperFlex<RoleDO> {}
