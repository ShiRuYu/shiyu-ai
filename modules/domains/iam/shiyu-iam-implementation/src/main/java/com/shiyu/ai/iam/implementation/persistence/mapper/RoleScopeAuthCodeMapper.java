package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleScopeAuthCodeDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * 角色-权限码关系表 {@code auth_role_scope_auth_code} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 仅继承 BaseMapperFlex 的通用增删改查；按角色/租户作用域增删授权由仓储层拼 QueryWrapper 完成。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface RoleScopeAuthCodeMapper extends BaseMapperFlex<RoleScopeAuthCodeDO> {}
