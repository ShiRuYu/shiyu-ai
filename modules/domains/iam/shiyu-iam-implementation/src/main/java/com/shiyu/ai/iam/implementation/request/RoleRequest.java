package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.iam.implementation.domain.model.RoleBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 角色创建/更新请求：角色归属单一租户（{@code tenantId} 必填），
 * {@code permissions} 为该角色获授的菜单/权限 ID 集合，保存时整体替换。
 */
@Data
@AutoMapper(target = RoleBO.class, reverseConvertGenerate = false)
@Schema(description = "角色创建/更新请求")
@SuppressWarnings("serial")
public class RoleRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 角色编码，租户内唯一。
     */
    @NotBlank(message = "角色编码不能为空")
    @Schema(description = "角色编码")
    private String code;

    /** 角色目标归属租户。父租户管理子租户角色时由 Service 校验后使用。 */
    @NotNull(message = "角色归属租户不能为空")
    @Schema(description = "角色归属租户ID")
    private Long tenantId;

    /**
     * 角色名称。
     */
    @NotBlank(message = "角色名称不能为空")
    @Schema(description = "角色名称")
    private String name;

    /**
     * 状态："1" 正常，"0" 停用。
     */
    @Schema(description = "状态（0停用 1正常）")
    private String status;

    /**
     * 备注。
     */
    @Schema(description = "备注")
    private String remark;

    /**
     * 授予该角色的菜单/权限 ID 列表，保存时整体替换原授权。
     */
    @Schema(description = "菜单/权限ID列表")
    private List<Long> permissions;
}
