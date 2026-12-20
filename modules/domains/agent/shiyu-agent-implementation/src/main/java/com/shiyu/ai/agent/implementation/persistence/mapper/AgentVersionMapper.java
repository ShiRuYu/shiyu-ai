package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentVersionDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * agent_version 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 无自定义 SQL：tenant_id、agent_id、version_number、del_flag 条件与 create_time 倒序由 AgentAdminRepositoryImpl 用 QueryWrapper 拼装。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AgentVersionMapper extends BaseMapperFlex<AgentVersionDO> {}
