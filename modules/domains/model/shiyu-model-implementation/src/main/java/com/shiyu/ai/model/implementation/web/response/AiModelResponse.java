package com.shiyu.ai.model.implementation.web.response;

import com.shiyu.ai.model.implementation.domain.model.AiModelBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * AI 模型响应数据：由 AiModelBO 同名映射，含回填的平台名称，不含任何凭证。
 */
@Data
@AutoMapper(target = AiModelBO.class)
public class AiModelResponse {
    /**
     * 模型 ID。
     */
    private Long id;
    /**
     * 所属平台 ID。
     */
    private Long platformId;
    /**
     * 调用供应商时用的模型名称。
     */
    private String modelName;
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
     * 所属平台名称。
     */
    private String platformName;
    /**
     * 是否平台默认模型，Y/N。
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
    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 更新时间。
     */
    private LocalDateTime updateTime;
}
