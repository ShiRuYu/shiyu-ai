package com.shiyu.ai.iam.implementation.request;

import lombok.Data;

/**
 * 字典项创建/更新请求：同一 {@code dictType} 下以 {@code dictValue} 区分选项，
 * {@code dictLabel} 为展示文本，排序与样式字段供前端下拉/标签渲染。
 */
@Data
public class DictRequest {
    /**
     * 字典类型编码，同类型字典项构成一组选项。
     */
    private String dictType;
    /**
     * 选项展示文本。
     */
    private String dictLabel;
    /**
     * 选项实际存储值，业务数据中保存此值。
     */
    private String dictValue;
    /**
     * 同类型内排序号，越小越靠前。
     */
    private Integer dictSort;
    /**
     * 前端标签样式类名，可为空。
     */
    private String cssClass;
    /**
     * 前端列表/标签配色类名（如 primary、success），可为空。
     */
    private String listClass;
    /**
     * 是否默认选项标记。
     */
    private String isDefault;
    /**
     * 备注。
     */
    private String remark;
    /**
     * 启用状态：1 启用，0 停用。
     */
    private Integer status;
}
