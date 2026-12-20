package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.IntentDefDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * agent_intent_def 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 无自定义 SQL：tenant_id、del_flag、enabled、status、priority 排序及 agent_id 指定值或 'default' 的或条件，由 IntentDefRepositoryImpl 用 QueryWrapper 拼装。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface IntentDefMapper extends BaseMapperFlex<IntentDefDO> {}
