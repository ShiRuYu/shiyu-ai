package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 一条用户—租户—角色分配项：表示把某角色授予用户且仅在指定租户内生效，租户与角色均必填。
 */
@Data
@Schema(description = "用户租户角色分配项")
public class UserTenantRoleRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 角色生效的租户 ID，必填。
     */
    @Schema(description = "租户 ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long tenantId;

    /**
     * 授予用户的角色 ID，必填，须归属上述租户。
     */
    @Schema(description = "角色 ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long roleId;
}
