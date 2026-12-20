package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.iam.implementation.domain.model.UserBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 用户创建/更新请求：账号归属由目标租户 {@code tenantId} 界定，
 * {@code roleIds} 为该租户内授予的角色，{@code postIds} 为岗位；密码仅在创建或重置时传入。
 */
@Data
@AutoMapper(target = UserBO.class, reverseConvertGenerate = false)
@Schema(description = "用户创建/更新请求")
public class UserRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 登录用户名。
     */
    @NotBlank(message = "用户名不能为空")
    @Schema(description = "用户名")
    private String username;

    /**
     * 初始/重置密码明文；更新时为空表示不修改密码。
     */
    @Schema(description = "密码")
    private String password;

    /**
     * 昵称。
     */
    @Schema(description = "昵称")
    private String nickName;

    /**
     * 邮箱。
     */
    @Schema(description = "邮箱")
    private String email;

    /**
     * 邮箱是否已验证（NULL=不指定：建号时为老账号 grandfather，更新时保持原值；TRUE=已验证；FALSE=未验证，登录拒绝）。
     * 仅管理员建号/更新时可显式指定；自助注册不走这里，注册成功后由服务端置 TRUE。
     */
    @Schema(description = "邮箱是否已验证（NULL=默认/保持原值，TRUE=已验证，FALSE=未验证）")
    private Boolean emailVerified;

    /**
     * 手机号。
     */
    @Schema(description = "手机号")
    private String phone;

    /**
     * 性别。
     */
    @Schema(description = "性别")
    private String gender;

    /**
     * 头像 URL。
     */
    @Schema(description = "头像URL")
    private String avatar;

    /**
     * 地址。
     */
    @Schema(description = "地址")
    private String address;

    /**
     * 状态："1" 正常，"0" 停用；停用账号不可登录。
     */
    @Schema(description = "状态（0停用 1正常）")
    private String status;

    /**
     * 备注。
     */
    @Schema(description = "备注")
    private String remark;

    /**
     * 在目标租户内授予用户的角色 ID 数组，保存时整体替换。
     */
    @Schema(description = "角色ID数组")
    private Long[] roleIds;

    /**
     * 目标租户 ID，用户与角色分配均限定在此租户作用域内。
     */
    @NotNull(message = "目标租户不能为空")
    @Schema(description = "目标租户ID")
    private Long tenantId;

    /**
     * 岗位 ID 数组。
     */
    @Schema(description = "岗位ID数组")
    private Long[] postIds;
}
