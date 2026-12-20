package com.shiyu.ai.iam.implementation.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 字典项返回视图：含所属租户、类型、标签、值、排序、前端样式与默认标记，供下拉选项与标签渲染。
 */
@Data
public class DictVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 字典项 ID。
     */
    private Long id;
    /**
     * 字典项所属租户 ID，字典按租户隔离。
     */
    private Long tenantId;
    /**
     * 字典类型编码，同类型字典项构成一组选项。
     */
    private String dictType;
    /**
     * 选项展示文本。
     */
    private String dictLabel;
    /**
     * 选项实际存储值。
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
     * 前端列表/标签配色类名，可为空。
     */
    private String listClass;
    /**
     * 是否默认选项标记。
     */
    private String isDefault;
    /**
     * 启用状态："1" 启用，"0" 停用。
     */
    private String status;
    /**
     * 备注。
     */
    private String remark;
    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 最近更新时间。
     */
    private LocalDateTime updateTime;
}
