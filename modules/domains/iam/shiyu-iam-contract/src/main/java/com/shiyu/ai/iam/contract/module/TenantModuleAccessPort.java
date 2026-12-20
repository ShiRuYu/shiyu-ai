package com.shiyu.ai.iam.contract.module;

import com.shiyu.ai.kernel.context.TenantId;

/**
 * 租户业务模块开关的查询端口：其他领域据此判断某租户是否已开通指定模块。
 * <p>只读查询，不负责开通或关闭模块；无启用记录时视为未开通。
 */
public interface TenantModuleAccessPort {

    /**
     * 判断指定租户是否启用业务模块。
     *
     * @param tenantId 当前租户标识。
     * @param moduleId 规范化业务模块标识。
     * @return 记录为启用时返回 true。
     */
    boolean isEnabled(TenantId tenantId, String moduleId);
}
