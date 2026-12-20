package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.MenuDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * 菜单表 {@code auth_menu} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 仅继承 BaseMapperFlex 的通用增删改查；按租户、父节点、节点类型与用户角色可见范围的查询由仓储层拼 QueryWrapper 完成。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface MenuMapper extends BaseMapperFlex<MenuDO> {}
