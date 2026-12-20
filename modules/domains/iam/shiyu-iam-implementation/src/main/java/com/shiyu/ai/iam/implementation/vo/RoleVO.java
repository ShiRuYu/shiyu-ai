package com.shiyu.ai.iam.implementation.vo;

import com.shiyu.ai.iam.implementation.domain.model.RoleBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 角色返回视图：含归属租户、编码、名称、状态，以及该角色已获授的菜单/权限 ID 列表。
 */
@Data
@AutoMapper(target = RoleBO.class)
@SuppressWarnings("serial")
public class RoleVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 角色 ID */
    private Long id;

    /**
     * 角色归属租户 ID，角色只在该租户内生效。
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
