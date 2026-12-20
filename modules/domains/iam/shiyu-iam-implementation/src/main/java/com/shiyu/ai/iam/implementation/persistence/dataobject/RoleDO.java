package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 角色表 {@code auth_role} 的持久化对象，与 {@link RoleBO} 双向映射：租户归属继承自 TenantEntity，
 * {@code code} 为鉴权比对的角色编码、{@code name} 为展示名、{@code remark} 为备注；
 * 角色的菜单与权限码授权不存本表，分别落在角色-菜单、角色-权限码关系表。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "auth_role")
@AutoMapper(target = RoleBO.class, reverseConvertGenerate = true)
public class RoleDO extends TenantEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 角色ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 角色编码 */
    private String code;

    /** 角色名称 */
    private String name;

    /** 备注 */
    private String remark;
}
