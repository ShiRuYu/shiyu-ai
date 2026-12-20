package com.shiyu.ai.iam.implementation.request;

import com.shiyu.ai.common.foundation.api.PageQuery;

import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 字典项分页查询请求，仅携带通用分页参数；字典按租户隔离，结果限于当前租户。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "字典分页查询请求")
public class DictPageRequest extends PageQuery {
    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;
}
