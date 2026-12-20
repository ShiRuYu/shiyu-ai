package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.NodeExecutionDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * agent_node_execution 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 无自定义 SQL：tenant_id + id 的条件更新、tenant_id + execution_id 查询与 start_time 升序由 NodeExecutionRepositoryImpl 用 QueryWrapper 拼装。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface NodeExecutionMapper extends BaseMapperFlex<NodeExecutionDO> {}
