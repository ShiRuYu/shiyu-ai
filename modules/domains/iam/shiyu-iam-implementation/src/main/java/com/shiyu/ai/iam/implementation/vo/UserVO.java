package com.shiyu.ai.iam.implementation.vo;

import com.shiyu.ai.iam.implementation.domain.model.UserBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 封装 用户 操作向调用方返回的传输数据。
 */
@Data
@AutoMapper(target = UserBO.class)
@SuppressWarnings("serial")
public class UserVO implements Serializable {

    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 用户 ID */
    private Long id;

    /** 用户名 */
    private String username;

    /** 状态（1正常 0停用） */
    private String status;

    /** 删除标志（0：正常 1：已删除） */
    private Integer delFlag;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

    /** 昵称 */
    private String nickName;

    /** 性别 */
    private String gender;

    /** 头像 */
    private String avatar;

    /** 地址 */
    private String address;

    /** 邮箱 */
    private String email;

    /** 邮箱是否已验证（NULL=老账号 grandfather，TRUE=已验证，FALSE=未验证） */
    private Boolean emailVerified;

    /** 手机号 */
    private String phone;

    /** 备注 */
    private String remark;

    /** 角色列表 */
    private List<RoleVO> roles;

    /** 当前租户作用域下已分配的角色 ID。 */
    private List<Long> roleIds;

    /** 当前角色 */
    private RoleVO currentRole;

    /** 扩展信息（JSON格式） */
    private String extInfo;

    /** 可用租户列表 */
    private List<TenantInfoVO> tenants;

    /** 子租户列表（含角色） */
    private List<TenantContextVO> subTenants;

    /** 当前租户ID */
    private Long currentTenantId;

    /**
     * homeTenantId 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Long homeTenantId;

    /**
     * switchMode 属性，保存当前对象中的业务数据或协作依赖。
     */
    private String switchMode;
}
