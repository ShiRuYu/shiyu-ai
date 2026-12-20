package com.shiyu.ai.model.implementation.web.request;

import com.shiyu.ai.model.implementation.domain.model.AiModelBO;

import io.github.linpeilie.annotations.AutoMapper;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

/**
 * 新增/更新 AI 模型的请求参数，同名映射为 AiModelBO；modelName 必填。
 */
@Data
@AutoMapper(target = AiModelBO.class, reverseConvertGenerate = false)
public class AiModelRequest {
    /**
     * 所属平台 ID。
     */
    private Long platformId;
    /**
     * 调用供应商时用的模型名称，必填。
     */
    @NotBlank private String modelName;

    /**
     * 模型显示名称。
     */
    private String displayName;
    /**
     * 模型描述。
     */
    private String description;
    /**
     * 模型级参数覆盖 JSON。
     */
    private String modelConfig;
    /**
     * 是否设为平台默认模型，Y/N。
     */
    private String isDefault;
    /**
     * 排序值。
     */
    private Integer sort;
    /**
     * 状态：1 启用、0 停用，与 BO/DO 的 Integer 口径一致；
     * 请求侧旧客户端传字符串 "1"/"0" 时由 Jackson 数值字符串强转兼容。
     */
    private Integer status;
}
