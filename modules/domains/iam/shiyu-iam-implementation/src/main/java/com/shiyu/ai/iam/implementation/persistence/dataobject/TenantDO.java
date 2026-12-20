package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.foundation.domain.BaseEntity;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 租户表 {@code auth_tenant} 的持久化对象，与 {@link TenantBO} 双向映射：{@code parentId} 构成租户树
 * （为空为根租户），{@code code} 为租户编码、{@code domain} 为绑定域名，联系人/负责人/电话/邮箱/地址为租户档案，
 * {@code order} 排序；授予租户的菜单与权限码落在租户-菜单、租户-权限码关系表，不存本表。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "auth_tenant")
@AutoMapper(target = TenantBO.class, reverseConvertGenerate = true)
public class TenantDO extends BaseEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 租户主键，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 父租户ID（null=根租户） */
    private Long parentId;

    /**
     * 租户编码，全局唯一。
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
}
