package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.datasource.DataSourceConfig;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.TenantAuthCodeDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * 租户-权限码关系表 {@code auth_tenant_auth_code} 的 MyBatis-Flex Mapper（AGENT 数据源），
 * 仅继承 BaseMapperFlex 的通用增删改查；按租户查询可用权限码、维护启用状态由仓储层拼 QueryWrapper 完成。
 */
@Mapper
@UseDataSource(DataSourceConfig.AGENT)
public interface TenantAuthCodeMapper extends BaseMapperFlex<TenantAuthCodeDO> {}
