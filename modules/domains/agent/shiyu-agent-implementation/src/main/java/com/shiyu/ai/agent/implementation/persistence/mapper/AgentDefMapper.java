package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentDefDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * agent_def 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 除 lockAgentDefinition 的 FOR UPDATE 行锁外无自定义 SQL：tenant_id、del_flag、status、name 等条件由 AgentAdminRepositoryImpl 与 AgentDefRepositoryImpl 用 QueryWrapper 拼装，租户与逻辑删除过滤不在本层注入。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AgentDefMapper extends BaseMapperFlex<AgentDefDO> {

    /** 锁定本租户未删除的 Agent 定义行直至事务结束；不存在时返回 null。 */
    @Select(
            "SELECT id FROM agent_def WHERE tenant_id = #{tenantId}"
                    + " AND agent_id = #{agentId} AND del_flag = 0 FOR UPDATE")
    Long lockAgentDefinition(@Param("tenantId") long tenantId, @Param("agentId") String agentId);
}
