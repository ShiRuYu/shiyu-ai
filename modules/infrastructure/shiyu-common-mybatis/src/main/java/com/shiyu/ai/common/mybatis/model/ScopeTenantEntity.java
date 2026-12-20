package com.shiyu.ai.common.mybatis.model;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * IAM 作用域类 DO（RoleScope、UserScope 系列）的租户实体基类：仅继承 TenantEntity
 * 带入 tenantId，自身未新增 scope 字段，作用域字段由各 DO 自行声明。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ScopeTenantEntity extends TenantEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;
}
