package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentCheckpointDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * agent_checkpoint 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 无自定义 SQL：tenant_id、checkpoint_id、execution_id 等条件由 AgentCheckpointRepositoryImpl 用 QueryWrapper 拼装，租户过滤不在本层注入。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AgentCheckpointMapper extends BaseMapperFlex<AgentCheckpointDO> {}
