package com.shiyu.ai.iam.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 租户领域对象：{@code parentId} 构成租户树（为空为根租户，{@code children} 为组装后的子租户），
 * {@code code} 为租户编码、{@code domain} 为绑定域名，联系人/负责人/电话/邮箱/地址为租户档案信息，
 * {@code order} 排序、{@code status} 启停。{@code menuIds}/{@code authCodeIds} 是授予该租户的菜单与权限码集合，
 * {@code adminRoleName}/{@code adminUsername}/{@code adminPassword} 仅为新建租户时初始化管理员角色与账号的入参，不落租户表。
 */
@Data
@SuppressWarnings("serial")
public class TenantBO implements Serializable {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 租户主键标识，新建未落库时为空。
     */
    private Long id;

    /** 父租户ID（null=根租户） */
    private Long parentId;

    /**
     * 租户编码，全局唯一，创建后不可改。
     */
    private String code;

    /**
     * 租户名称。
     */
    private String name;

    /**
     * 租户联系人姓名，可空。
     */
    private String contactName;

    /**
     * 租户联系人电话，可空。
     */
    private String contactPhone;

    /**
     * 租户地址，可空。
     */
    private String address;

    /**
     * 租户绑定的访问域名，可空。
     */
    private String domain;

    /**
     * 租户简介，可空。
     */
    private String intro;

    /** 排序 */
    private Integer order;

    /** 负责人 */
    private String leader;

    /** 联系电话 */
    private String phone;

    /** 邮箱 */
    private String email;

    /** 备注 */
    private String remark;

    /**
     * 状态：1 启用/生效，0 停用/失效。
     */
    private Integer status;

    /**
     * 逻辑删除标记：0 未删除，1 已删除。
     */
    private Integer delFlag;

    /**
     * 创建人账号。
     */
    private String createBy;

    /**
     * 创建时间。
     */
    private LocalDateTime createTime;

    /**
     * 最后修改人账号。
     */
    private String updateBy;

    /**
     * 最后修改时间。
     */
    private LocalDateTime updateTime;

    /** 子租户列表 */
    private List<TenantBO> children;

    /**
     * 创建/编辑租户时一并授予的菜单标识集合。
     */
    private List<Long> menuIds;

    /**
     * 创建/编辑租户时一并授予的权限码标识集合。
     */
    private List<Long> authCodeIds;

    /**
     * 新建租户时初始管理员角色的名称。
     */
    private String adminRoleName;

    /**
     * 新建租户时初始管理员的登录账号。
     */
    private String adminUsername;

    /**
     * 新建租户时初始管理员的初始密码（明文入参，落库前加密）。
     */
    private String adminPassword;
}
