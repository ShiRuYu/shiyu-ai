package com.shiyu.ai.common.foundation.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 下拉选项视图对象：id、展示名称，及平台编码与业务值（如模型名称）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IdNameOptionVO {

    /** 选项 ID。 */
    private Long id;

    /** 选项展示名称。 */
    private String name;

    /** 平台编码 */
    private String code;

    /** 业务值（模型名称等） */
    private String value;

    /** 是否默认选项（Y 是 / N 否），无默认概念的选项可为空。 */
    private String isDefault;
}
