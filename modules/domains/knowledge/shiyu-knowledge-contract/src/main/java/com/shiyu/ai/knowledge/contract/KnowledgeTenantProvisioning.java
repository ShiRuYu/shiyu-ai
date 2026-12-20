package com.shiyu.ai.knowledge.contract;

import com.shiyu.ai.kernel.context.TenantId;

/**
 * 租户开通时初始化知识域默认数据的入口；实现须幂等，已有默认知识空间时不重复创建。
 */
public interface KnowledgeTenantProvisioning {

    /**
     * 初始化指定租户的默认配置。
     *
     * @param tenantId 租户标识，不得为空
     */
    void initializeTenantDefaults(TenantId tenantId);
}
