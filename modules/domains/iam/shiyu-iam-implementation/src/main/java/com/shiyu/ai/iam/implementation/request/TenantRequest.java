package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.iam.implementation.domain.model.TenantBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 租户创建/更新请求：{@code parentId} 为空为根租户，编码全局唯一。
 * <p>创建时可一并指定初始菜单与权限码授予，并开通租户超级管理员角色及管理员账号。
 */
@Data
@AutoMapper(target = TenantBO.class, reverseConvertGenerate = false)
@Schema(description = "租户创建/更新请求")
@SuppressWarnings("serial")
public class TenantRequest implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 父租户 ID，为空表示根租户。
     */
    @Schema(description = "父租户ID（null=根租户）")
    private Long parentId;

    /**
     * 租户编码，全局唯一。
     */
    @NotBlank(message = "租户编码不能为空")
    @Schema(description = "租户编码（唯一）")
    private String code;

    /**
     * 租户名称。
     */
    @NotBlank(message = "租户名称不能为空")
    @Schema(description = "租户名称")
    private String name;

    /**
     * 租户联系人姓名。
     */
    @Schema(description = "联系人")
    private String contactName;

    /**
     * 租户联系电话。
     */
    @Schema(description = "联系电话")
    private String contactPhone;

    /**
     * 租户地址。
     */
    @Schema(description = "地址")
    private String address;

    /**
     * 租户绑定域名，可为空。
     */
    @Schema(description = "域名")
    private String domain;

    /**
     * 租户简介。
     */
    @Schema(description = "简介")
    private String intro;

    /**
     * 同级租户排序号，越小越靠前。
     */
    @Schema(description = "排序")
    private Integer order;

    /**
     * 租户负责人。
     */
    @Schema(description = "负责人")
    private String leader;

    /**
     * 租户联系邮箱。
     */
    @Schema(description = "邮箱")
    private String email;

    /**
     * 备注。
     */
    @Schema(description = "备注")
    private String remark;

    /**
     * 状态："1" 正常，"0" 停用；停用租户不可登录与切换进入。
     */
    @Schema(description = "状态（0停用 1正常）")
    private String status;

    /**
     * 创建时授予新租户的菜单 ID 列表，取自操作者当前租户并克隆到新租户。
     */
    private List<Long> menuIds;

    /**
     * 创建时授予新租户的权限码 ID 列表，决定该租户可再分配给角色的权限上限。
     */
    private List<Long> authCodeIds;

    /**
     * 新建租户超级管理员角色的名称。
     */
    @Schema(description = "租户超级管理员角色名称")
    private String adminRoleName;

    /**
     * 租户管理员登录用户名，创建时一并开通账号。
     */
    @Schema(description = "租户管理员用户名")
    private String adminUsername;

    /**
     * 租户管理员初始密码明文，服务端加密后存储。
     */
    @Schema(description = "租户管理员初始密码")
    private String adminPassword;
}
