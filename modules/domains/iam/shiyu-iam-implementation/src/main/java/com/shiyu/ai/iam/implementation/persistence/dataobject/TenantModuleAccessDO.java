package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Table;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 租户-业务模块开通表 {@code auth_tenant_module} 的持久化对象：{@code tenantId} 指向租户、
 * {@code moduleId} 为业务模块标识，{@code status} 为 1 表示该模块对该租户已开通，
 * {@code createTime}/{@code updateTime} 记录开通与变更时间。
 */
@Data
@Table("auth_tenant_module")
public class TenantModuleAccessDO {

    /** 当前记录所属租户。 */
    @Column(tenantId = true)
    private Long tenantId;

    /** 业务模块规范标识。 */
    private String moduleId;

    /** 启用状态（1 启用，0 关闭）。 */
    private Integer status;

    /** 创建时间。 */
    private LocalDateTime createTime;

    /** 更新时间。 */
    private LocalDateTime updateTime;
}
