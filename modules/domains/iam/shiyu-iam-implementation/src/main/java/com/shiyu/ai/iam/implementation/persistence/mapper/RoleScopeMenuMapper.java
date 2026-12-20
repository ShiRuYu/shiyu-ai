package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleScopeMenuDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * 角色-菜单关系表 {@code auth_role_scope_menu} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 仅继承 BaseMapperFlex 的通用增删改查；按角色/租户作用域查询与重写菜单授权由仓储层拼 QueryWrapper 完成。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface RoleScopeMenuMapper extends BaseMapperFlex<RoleScopeMenuDO> {}
