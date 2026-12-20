package com.shiyu.ai.iam.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 菜单/路由节点领域对象：{@code tenantId} 为归属租户，{@code parentId} 构成菜单树
 * （{@code children} 为组装后的子节点），{@code type} 区分 CATALOG/MENU/LINK/EMBEDDED/BUTTON 等节点类型，
 * {@code path}/{@code redirect}/{@code component}/{@code layout}/{@code keepAlive}/{@code show} 描述前端路由与呈现，
 * {@code order} 排序、{@code status} 启停。租户可见范围与角色可见范围分别由租户-菜单、角色-菜单关系限定。
 */
@Data
@SuppressWarnings("serial")
public class MenuBO implements Serializable {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 菜单 ID */
    private Long id;

    /** 菜单归属租户。按权限模型，始终为根租户 ID。 */
    private Long tenantId;

    /** 菜单名称 */
    private String name;

    /** 菜单编码 */
    private String code;

    /** 菜单类型（CATALOG/MENU） */
    private String type;

    /** 父菜单 ID */
    private Long parentId;

    /** 路径 */
    private String path;

    /** 重定向地址 */
    private String redirect;

    /** 图标 */
    private String icon;

    /** 组件 */
    private String component;

    /** 布局 */
    private String layout;

    /** 是否缓存 */
    private Boolean keepAlive;

    /** 请求方法 */
    private String method;

    /** 描述 */
    private String description;

    /** 是否显示 */
    private Boolean show;

    /** 状态（1正常 0停用） */
    private Integer status;

    /** 排序 */
    private Integer order;

    /** 删除标志（0：正常 1：已删除） */
    private Integer delFlag;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

    /** 子菜单列表 */
    private List<MenuBO> children;
}
