package com.shiyu.ai.iam.implementation.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户的一条租户角色分配视图：某租户下授予该用户的角色，含租户与角色的名称、编码便于管理界面展示。
 */
@Data
public class UserTenantAssignmentVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 角色生效的租户 ID。
     */
    private Long tenantId;
    /**
     * 租户名称。
     */
    private String tenantName;
    /**
     * 授予用户的角色 ID。
     */
    private Long roleId;
    /**
     * 角色名称。
     */
    private String roleName;
    /**
     * 角色编码。
     */
    private String roleCode;
}
