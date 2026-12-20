package com.shiyu.ai.iam.implementation.persistence.mapper;

import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.iam.implementation.persistence.dataobject.TenantModuleAccessDO;
import org.apache.ibatis.annotations.Mapper;

/**
 * 租户-业务模块开通表 {@code auth_tenant_module} 的 MyBatis-Flex Mapper，
 * 仅继承 BaseMapperFlex 的通用增删改查；按租户与 moduleId 判断开通状态、初始化默认开通由仓储层拼 QueryWrapper 完成。
 */
@Mapper
public interface TenantModuleAccessMapper extends BaseMapperFlex<TenantModuleAccessDO> {}
