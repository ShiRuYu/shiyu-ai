package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.common.foundation.api.PageQuery;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 角色分页查询条件，继承通用分页参数，可按角色名称模糊过滤当前租户的角色。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "角色分页查询请求")
public class RolePageRequest extends PageQuery {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /**
     * 角色名称模糊查询条件，为空不过滤。
     */
    @Schema(description = "角色名称（模糊查询）")
    private String name;
}
