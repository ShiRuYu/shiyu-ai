package com.shiyu.ai.agent.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AuditLogDO;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;

import org.apache.ibatis.annotations.Mapper;

/**
 * observation_audit_log 表的 MyBatis-Flex Mapper，绑定 AGENT 数据源，继承 BaseMapperFlex 获得单表增删改查。
 * 实际只被 AuditLogRepositoryImpl 用于 insertSelective 追加审计行；租户校验与 userId 正数校验在仓储层完成，本层不注入条件。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface AuditLogMapper extends BaseMapperFlex<AuditLogDO> {}
