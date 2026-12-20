package com.shiyu.ai.common.foundation.domain;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 带租户归属的实体基类：在 {@link BaseEntity} 审计字段之上增加 tenantId，
 * 租户内数据查询与写入均按此字段隔离。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class TenantModel extends BaseEntity {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 所属租户 ID，数据按此隔离。 */
    private Long tenantId;
}
