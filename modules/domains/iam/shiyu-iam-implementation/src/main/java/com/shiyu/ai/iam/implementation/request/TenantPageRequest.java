package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.common.foundation.api.PageQuery;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 租户分页查询条件，继承通用分页参数，可按名称、编码与状态过滤；可见范围受操作者租户作用域限制。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class TenantPageRequest extends PageQuery {
    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;
    /**
     * 租户名称过滤条件，为空不过滤。
     */
    private String name;
    /**
     * 租户编码过滤条件，为空不过滤。
     */
    private String code;
    /**
     * 状态过滤条件：1 正常，0 停用，为空不过滤。
     */
    private Integer status;
}
