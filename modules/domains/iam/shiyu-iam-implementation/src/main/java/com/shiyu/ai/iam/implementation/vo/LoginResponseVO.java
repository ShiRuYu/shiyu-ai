package com.shiyu.ai.iam.implementation.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 登录成功返回：访问令牌及有效期、用户基本信息、当前/归属租户与可切换租户列表，
 * 前端据此建立会话并渲染租户切换入口。
 */
@Data
@SuppressWarnings("serial")
public class LoginResponseVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 用户 ID */
    private Long id;

    /** 密码哈希占位，@JsonIgnore 保证不序列化下发 */
    @JsonIgnore private String password;

    /** 真实姓名 */
    private String realName;

    /** 角色列表 */
    private List<String> roles;

    /** 用户名 */
    private String username;

    /** 首页路径（可选） */
    private String homePath;

    /** 访问令牌 */
    private String accessToken;

    /** 令牌类型（默认 Bearer） */
    private String tokenType = "Bearer";

    /** 过期时间（秒） */
    private Long expiresIn;

    /** 当前租户ID */
    private Long currentTenantId;

    /**
     * 归属（主）租户 ID，与当前租户不同表示正以切换身份进入其他租户。
     */
    private Long homeTenantId;

    /**
     * 租户切换模式：NORMAL 普通进入，PARENT_SUPER_ADMIN 父级超管委派进入子租户。
     */
    private String switchMode;

    /** 当前租户名称 */
    private String tenantName;

    /** 可用租户列表 */
    private List<TenantInfoVO> tenants;

    /** 是否必须修改密码（仍在使用种子默认口令时为 true，前端应强制跳改密） */
    private boolean mustChangePassword;

    /** 子租户列表（含角色） */
    private List<TenantContextVO> subTenants;
}
