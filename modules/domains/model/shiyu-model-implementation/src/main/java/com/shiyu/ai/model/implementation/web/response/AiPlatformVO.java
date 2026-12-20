package com.shiyu.ai.model.implementation.web.response;

import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;

import io.github.linpeilie.annotations.AutoMapper;
import io.github.linpeilie.annotations.AutoMappers;
import io.swagger.v3.oas.annotations.media.Schema;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * AI 平台视图对象：由 AiPlatformBO 或 AiPlatformResponse 同名映射，供列表/详情接口返回，故意不包含 apiKey。
 */
@Data
@AutoMappers({
    @AutoMapper(target = AiPlatformBO.class),
    @AutoMapper(target = AiPlatformResponse.class)
})
public class AiPlatformVO implements Serializable {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 平台 ID。
     */
    private Long id;
    /**
     * 平台名称。
     */
    private String name;
    /**
     * 平台编码。
     */
    private String code;

    @Schema(
            description = "平台接口适配器协议",
            allowableValues = {"OPENAI_COMPATIBLE", "OLLAMA"})
    private String adapterType;

    /**
     * 平台 API 地址。
     */
    private String baseUrl;
    /**
     * 默认温度参数。
     */
    private Double temperature;
    /**
     * 默认最大 token 数。
     */
    private Integer maxTokens;
    /**
     * 默认最大重试次数。
     */
    private Integer maxRetries;
    /**
     * 可用模型列表 JSON 数组。
     */
    private String availableModels;
    /**
     * 扩展配置 JSON 对象。
     */
    private String extraConfig;
    /**
     * 是否租户默认平台，Y/N。
     */
    private String isDefault;
    /**
     * 状态：1 启用、0 停用，与 BO/DO 的 Integer 口径一致；
     * 请求侧旧客户端传字符串 "1"/"0" 时由 Jackson 数值字符串强转兼容。
     */
    private Integer status;
    /**
     * 排序值。
     */
    private Integer sort;
    /**
     * 备注。
     */
    private String remark;
    /**
     * 创建时间。
     */
    private LocalDateTime createTime;
    /**
     * 更新时间。
     */
    private LocalDateTime updateTime;
}
