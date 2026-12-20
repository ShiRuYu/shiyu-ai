package com.shiyu.ai.model.implementation.web.response;

import com.shiyu.ai.model.implementation.domain.model.AiModelBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.github.linpeilie.annotations.AutoMappers;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 模型视图对象：由 AiModelBO 或 AiModelResponse 同名映射，供列表/详情接口返回，不含任何凭证。
 */
@Data
@AutoMappers({@AutoMapper(target = AiModelBO.class), @AutoMapper(target = AiModelResponse.class)})
public class AiModelVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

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
