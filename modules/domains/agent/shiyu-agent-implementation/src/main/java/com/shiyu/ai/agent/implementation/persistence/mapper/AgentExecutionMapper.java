package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentExecutionDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * agent_execution 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 无自定义 SQL：暂停/恢复的状态 CAS（tenant_id + execution_id + 期望 status 的条件更新）由 AgentExecutionRepositoryImpl 用 QueryWrapper 拼装后经 updateByQuery 执行。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AgentExecutionMapper extends BaseMapperFlex<AgentExecutionDO> {}
