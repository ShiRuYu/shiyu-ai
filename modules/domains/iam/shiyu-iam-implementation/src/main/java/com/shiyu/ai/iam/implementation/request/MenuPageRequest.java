package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.common.foundation.api.PageQuery;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 菜单分页查询条件，继承通用分页参数，可按名称、编码、类型与状态过滤当前租户的菜单。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MenuPageRequest extends PageQuery {
    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;
    /**
     * 菜单名称过滤条件，为空不过滤。
     */
    private String name;
    /**
     * 菜单编码过滤条件，为空不过滤。
     */
    private String code;
    /**
     * 菜单类型过滤条件：CATALOG/MENU/LINK/EMBEDDED，为空不过滤。
     */
    private String type;
    /**
     * 状态过滤条件：1 正常，0 停用，为空不过滤。
     */
    private Integer status;
}
