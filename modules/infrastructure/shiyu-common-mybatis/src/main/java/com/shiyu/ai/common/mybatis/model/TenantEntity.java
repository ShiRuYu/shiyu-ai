package com.shiyu.ai.common.mybatis.model;

import com.mybatisflex.annotation.Column;
import com.shiyu.ai.common.foundation.domain.BaseEntity;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 带租户归属的实体基类：在 BaseEntity 审计字段之外加 tenantId
 * （{@code @Column(tenantId = true)}），Flex 据此自动拼租户条件并补齐新行租户值，
 * TenantConsistencyListener 据此校验与当前作用域一致。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class TenantEntity extends BaseEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 租户ID */
    @Column(tenantId = true)
    private Long tenantId;
}
