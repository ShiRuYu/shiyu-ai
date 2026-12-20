package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 批量分配或移除角色的请求体：角色由路径参数指定，本体给出目标用户集合与角色生效的租户作用域。
 * <p>租户必填，分配只在该租户内生效，不跨租户扩散。
 */
@Data
@Schema(description = "分配/移除用户角色请求")
@SuppressWarnings("serial")
public class AssignUserRolesRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 用户 ID 列表 */
    @Schema(description = "需分配/移除角色的用户ID列表")
    private List<Long> userIds;

    /** 角色生效的目标租户 ID。 */
    @NotNull
    @Schema(description = "角色生效的目标租户ID", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long tenantId;
}
