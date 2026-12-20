package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.common.foundation.api.PageQuery;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 权限码分页查询条件，继承通用分页参数，可按编码与名称过滤；结果限于当前租户已获授的权限码。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AuthCodePageRequest extends PageQuery {
    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;
    /**
     * 权限编码过滤条件，为空不过滤。
     */
    private String code;
    /**
     * 权限码名称过滤条件，为空不过滤。
     */
    private String name;
}
