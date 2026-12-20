package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentDefDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * agent_def 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 无自定义 SQL：tenant_id、del_flag、status、name 等条件由 AgentAdminRepositoryImpl 与 AgentDefRepositoryImpl 用 QueryWrapper 拼装，租户与逻辑删除过滤不在本层注入。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AgentDefMapper extends BaseMapperFlex<AgentDefDO> {}
