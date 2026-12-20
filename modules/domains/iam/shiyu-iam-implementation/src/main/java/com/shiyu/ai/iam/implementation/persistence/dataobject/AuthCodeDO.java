package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.foundation.domain.BaseEntity;
import com.shiyu.ai.iam.implementation.domain.model.AuthCodeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 权限码表 {@code auth_auth_code} 的持久化对象，与 {@link AuthCodeBO} 双向映射：
 * {@code code} 为鉴权比对的权限编码、{@code name} 为展示名；全局定义、无租户列，
 * 租户可用范围与角色持有关系分别落在租户-权限码、角色-权限码关系表。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "auth_auth_code")
@AutoMapper(target = AuthCodeBO.class, reverseConvertGenerate = true)
public class AuthCodeDO extends BaseEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 权限码 ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 权限编码 */
    private String code;

    /** 权限名称 */
    private String name;
}
