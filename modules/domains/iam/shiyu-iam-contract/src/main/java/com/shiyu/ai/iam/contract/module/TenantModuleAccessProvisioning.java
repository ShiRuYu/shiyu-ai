package com.shiyu.ai.iam.contract.module;

import com.shiyu.ai.kernel.context.TenantId;

/**
 * 租户模块开通的初始化契约：新租户创建后为其补齐已装配模块的默认启用记录。
 * <p>与只读的 {@link TenantModuleAccessPort} 分开，避免查询方误触发写入。
 */
public interface TenantModuleAccessProvisioning {

    /**
     * 为指定租户补齐已装配模块的默认启用记录。
     *
     * @param tenantId 目标租户标识；必须与当前租户作用域一致
     */
    void initializeTenantDefaults(TenantId tenantId);
}
