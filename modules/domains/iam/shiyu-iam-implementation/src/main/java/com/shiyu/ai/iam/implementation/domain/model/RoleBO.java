package com.shiyu.ai.iam.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 角色领域对象：{@code tenantId} 为归属租户，{@code code} 为鉴权比对的角色编码、{@code name} 为展示名，
 * {@code status} 控制启停。{@code permissions} 不是权限码而是该角色被授予的菜单 ID 集合
 * （对应角色-菜单关系），在角色详情查询与保存时填充/消费。
 */
@Data
@SuppressWarnings("serial")
public class RoleBO implements Serializable {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 角色 ID */
    private Long id;

    /**
     * 所属租户标识。
     */
    private Long tenantId;

    /** 角色编码 */
    private String code;

    /** 角色名称 */
    private String name;

    /** 状态（1正常 0停用） */
    private Integer status;

    /** 备注 */
    private String remark;

    /** 删除标志（0：正常 1：已删除） */
    private Integer delFlag;

    /** 创建时间 */
    private Date createTime;

    /** 更新时间 */
    private Date updateTime;

    /** 权限菜单ID列表 */
    private List<Long> permissions;
}
