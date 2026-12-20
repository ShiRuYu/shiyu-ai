package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.common.foundation.api.PageQuery;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用户分页查询条件，继承通用分页参数，可按用户名模糊过滤当前租户作用域内的用户。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "用户分页查询请求")
public class UserPageRequest extends PageQuery {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 用户名模糊查询条件，为空不过滤。
     */
    @Schema(description = "用户名（模糊查询）")
    private String username;
}
