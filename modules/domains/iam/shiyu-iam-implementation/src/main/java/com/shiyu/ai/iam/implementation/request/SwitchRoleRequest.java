package com.shiyu.ai.iam.implementation.request;

import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 切换当前生效角色的请求：目标角色须是当前用户在当前租户内已获授的角色。
 */
@Data
@Schema(description = "切换角色请求")
public class SwitchRoleRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 目标角色 ID，须为当前用户在当前租户内已获授的角色。
     */
    @NotNull(message = "角色ID不能为空")
    @Schema(description = "目标角色ID")
    private Long roleId;
}
