package com.shiyu.ai.iam.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.BaseEntity;
import com.shiyu.ai.common.foundation.validate.AddGroup;
import com.shiyu.ai.common.foundation.validate.EditGroup;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 字典项领域对象：以 {@code tenantId} 归属租户，{@code dictType} 分组，
 * {@code dictLabel}/{@code dictValue} 为展示文本与存储值，{@code dictSort} 决定同组内排序，
 * {@code cssClass}/{@code listClass}/{@code isDefault} 控制前端样式与默认项，{@code status} 控制启停。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class DictBO extends BaseEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 字典ID */
    @NotNull(
            message = "字典ID不能为空",
            groups = {EditGroup.class})
    private Long id;

    /** 字典归属租户。由 Service 显式设置，父租户操作子租户时为目标租户。 */
    private Long tenantId;

    /** 字典类型 */
    @NotBlank(
            message = "字典类型不能为空",
            groups = {AddGroup.class, EditGroup.class})
    @Size(min = 0, max = 100, message = "字典类型长度不能超过{max}个字符")
    private String dictType;

    /** 字典标签 */
    @NotBlank(
            message = "字典标签不能为空",
            groups = {AddGroup.class, EditGroup.class})
    @Size(min = 0, max = 100, message = "字典标签长度不能超过{max}个字符")
    private String dictLabel;

    /** 字典键值 */
    @NotBlank(
            message = "字典键值不能为空",
            groups = {AddGroup.class, EditGroup.class})
    @Size(min = 0, max = 100, message = "字典键值长度不能超过{max}个字符")
    private String dictValue;

    /** 字典排序 */
    @NotNull(
            message = "字典排序不能为空",
            groups = {AddGroup.class, EditGroup.class})
    private Integer dictSort;

    /** 样式属性 */
    private String cssClass;

    /** 表格回显样式 */
    private String listClass;

    /** 是否默认（Y是 N否） */
    private String isDefault;

    /** 备注 */
    private String remark;

    /** 状态（依据业务灵活定义） */
    private Integer status;
}
