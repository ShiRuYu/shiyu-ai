package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 切换当前生效租户的请求：目标租户须在用户可进入范围内，切换后角色与权限按新租户重新计算。
 */
@Data
@Schema(description = "切换租户请求")
public class SwitchTenantRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 目标租户 ID，须在用户可进入的租户范围内。
     */
    @NotNull(message = "租户ID不能为空")
    @Schema(description = "目标租户ID")
    private Long tenantId;
}
