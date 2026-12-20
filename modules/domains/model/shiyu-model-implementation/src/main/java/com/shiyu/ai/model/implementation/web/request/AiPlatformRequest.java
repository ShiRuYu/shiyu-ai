package com.shiyu.ai.model.implementation.web.request;

import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;
import com.shiyu.ai.model.implementation.web.request.validation.ValidPlatformCode;

import io.github.linpeilie.annotations.AutoMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import lombok.Data;
import lombok.ToString;

/**
 * 新增/更新 AI 平台的请求参数，同名映射为 AiPlatformBO；name、code 必填且 code 需通过平台编码校验，apiKey 不进 toString。
 */
@Data
@AutoMapper(target = AiPlatformBO.class, reverseConvertGenerate = false)
public class AiPlatformRequest {
    /**
     * 平台名称，必填。
     */
    @NotBlank private String name;

    /**
     * 平台编码，必填且需符合编码规则。
     */
    @NotBlank
    @ValidPlatformCode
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
     * 平台 API 密钥，最长 340 字符；更新时为空表示保留旧值。
     */
    @ToString.Exclude
    @Size(max = 340)
    private String apiKey;

    /** 更新平台时明确清除已保存的密钥；省略或为 false 表示保留旧值。 */
    private Boolean clearApiKey;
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
     * 是否设为租户默认平台，Y/N。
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
}
