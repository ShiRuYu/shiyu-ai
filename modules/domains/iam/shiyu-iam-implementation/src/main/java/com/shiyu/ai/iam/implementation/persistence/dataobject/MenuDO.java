package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.iam.implementation.domain.model.MenuBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 菜单表 {@code auth_menu} 的持久化对象，与 {@link MenuBO} 双向映射：租户归属继承自 TenantEntity，
 * {@code parentId} 构成菜单树，{@code type} 区分 CATALOG/MENU/LINK/EMBEDDED/BUTTON 等节点类型，
 * {@code path}/{@code redirect}/{@code component}/{@code layout}/{@code keepAlive}/{@code show} 描述前端路由与呈现，{@code order} 排序。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "auth_menu")
@AutoMapper(target = MenuBO.class, reverseConvertGenerate = true)
public class MenuDO extends TenantEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 菜单ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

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

    /** 排序 */
    private Integer order;
}
