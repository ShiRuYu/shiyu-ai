package com.shiyu.ai.model.implementation.domain.model;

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
 * AI 模型领域对象：隶属某个平台，modelName 为调用供应商时用的模型名；新增/编辑校验平台与模型名必填，编辑时 id 必填；isDefault=Y 表示该平台默认模型。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AiModelBO extends BaseEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 模型 ID */
    @NotNull(
            message = "模型ID不能为空",
            groups = {EditGroup.class})
    private Long id;

    /** 所属平台 ID */
    @NotNull(
            message = "平台ID不能为空",
            groups = {AddGroup.class, EditGroup.class})
    private Long platformId;

    /** 模型名称 */
    @NotBlank(
            message = "模型名称不能为空",
            groups = {AddGroup.class, EditGroup.class})
    @Size(max = 100, message = "模型名称长度不能超过{max}个字符")
    private String modelName;

    /** 模型显示名称 */
    @Size(max = 100, message = "模型显示名称长度不能超过{max}个字符")
    private String displayName;

    /** 模型描述 */
    @Size(max = 500, message = "模型描述长度不能超过{max}个字符")
    private String description;

    /** 模型级参数覆盖（JSON） */
    private String modelConfig;

    /** 是否默认模型（Y/N） */
    private String isDefault;

    /** 排序 */
    private Integer sort;

    /** 平台名 */
    private String platformName;

    /**
     * 状态，1 为启用；按平台查询与默认模型查询只取启用记录。
     */
    private Integer status;
}
