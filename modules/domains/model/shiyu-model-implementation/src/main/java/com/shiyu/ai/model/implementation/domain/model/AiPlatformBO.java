package com.shiyu.ai.model.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.BaseEntity;
import com.shiyu.ai.common.foundation.validate.AddGroup;
import com.shiyu.ai.common.foundation.validate.EditGroup;

import com.shiyu.ai.model.contract.model.PlatformAdapterType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.io.Serial;

/**
 * AI 平台领域对象：以 code 标识供应商，adapterType 决定协议适配器（默认 OPENAI_COMPATIBLE），baseUrl/apiKey 为调用地址与凭证（apiKey 不进 toString）；新增/编辑校验名称与编码必填，编辑时 id 必填；isDefault=Y 表示租户默认平台。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AiPlatformBO extends BaseEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 平台 ID */
    @NotNull(
            message = "平台ID不能为空",
            groups = {EditGroup.class})
    private Long id;

    /** 平台名称 */
    @NotBlank(
            message = "平台名称不能为空",
            groups = {AddGroup.class, EditGroup.class})
    @Size(max = 50, message = "平台名称长度不能超过{max}个字符")
    private String name;

    /** 平台编码 */
    @NotBlank(
            message = "平台编码不能为空",
            groups = {AddGroup.class, EditGroup.class})
    @Size(max = 50, message = "平台编码长度不能超过{max}个字符")
    private String code;

    /** 访问平台时使用的协议适配器类型。 */
    private String adapterType = PlatformAdapterType.OPENAI_COMPATIBLE.name();

    /** 模型平台 API 地址。 */
    @Size(max = 500, message = "Base URL 长度不能超过{max}个字符")
    private String baseUrl;

    /** 访问平台所需的 API 密钥。 */
    @ToString.Exclude
    @Size(max = 340, message = "API Key 长度不能超过{max}个字符")
    private String apiKey;

    /** 默认温度参数。 */
    private Double temperature;

    /** 默认最大 Token 数 */
    private Integer maxTokens;

    /** 默认最大重试次数 */
    private Integer maxRetries;

    /** 可用模型列表（JSON 数组） */
    private String availableModels;

    /** 扩展配置（JSON 对象，Agent 数据源等） */
    private String extraConfig;

    /** 是否默认平台（Y/N） */
    private String isDefault;

    /** 备注 */
    private String remark;

    /**
     * 状态，1 为启用；启用列表、默认平台与下拉选项只取启用记录。
     */
    private Integer status;
}
