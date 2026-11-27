package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

/**
 * 企业仓储各聚合仓储的共享基类：租户校验与影响行数校验。
 * 仅供同一包内的仓储实现继承，不注册为 Spring Bean。
 */
abstract class KnowledgeEnterpriseRepositorySupport {

    protected static void requireTenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId must not be null");
        TenantScope.requireMatches(tenantId);
    }

    protected static void requireAffected(int rows, String operation) {
        if (rows < 1) {
            throw new IllegalStateException(operation + " affected no rows");
        }
    }
}
