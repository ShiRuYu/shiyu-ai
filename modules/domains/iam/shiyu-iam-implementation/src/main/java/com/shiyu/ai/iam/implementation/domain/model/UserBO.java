package com.shiyu.ai.iam.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 用户领域对象：{@code username} 为登录名、{@code password} 存 BCrypt 散列，昵称/性别/头像/地址/
 * 邮箱（{@code emailVerified} 标记是否已验证）/手机为账号档案，{@code status} 启停。用户本身不带租户归属，
 * 其在各租户下的角色由用户-角色关系表达；{@code roles}/{@code roleIds}/{@code currentRole} 为查询时组装的角色视图，
 * {@code extInfo} 为 JSON 扩展字段，SaToken 的 token 与 session 数据即持久化于此。
 */
@Data
@SuppressWarnings("serial")
public class UserBO implements Serializable {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 用户 ID */
    private Long id;

    /** 用户名 */
    private String username;

    /** 密码 */
    private String password;

    /** 状态（1正常 0停用） */
    private Integer status;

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

    /**
     * 邮箱是否已验证（NULL=老账号 grandfather，登录放行；TRUE=已验证；FALSE=未验证，登录拒绝）。
     * 注册与找回密码凭邮箱验证码成功后置 TRUE；管理员建号默认 NULL；管理员更新可显式改值。
     */
    private Boolean emailVerified;

    /** 手机号 */
    private String phone;

    /** 备注 */
    private String remark;

    /** 角色列表 */
    private List<RoleBO> roles;

    /** 当前租户作用域下已分配的角色 ID（仅用于详情返回，不映射数据库字段）。 */
    private List<Long> roleIds;

    /** 当前角色 */
    private RoleBO currentRole;

    /** 扩展信息（JSON格式） */
    private String extInfo;
}
