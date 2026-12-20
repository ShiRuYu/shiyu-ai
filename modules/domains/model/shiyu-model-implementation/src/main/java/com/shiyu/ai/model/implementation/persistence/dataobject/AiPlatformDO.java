package com.shiyu.ai.model.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.model.implementation.domain.model.AiPlatformBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

import java.io.Serial;

/**
 * AI 平台表 model_ai_platform 的持久化对象，与 AiPlatformBO 双向同名映射；apiKey 以密文保存且不进 toString，租户、状态、删除标记等公共字段继承自 TenantEntity。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "model_ai_platform")
@AutoMapper(target = AiPlatformBO.class, reverseConvertGenerate = true)
public class AiPlatformDO extends TenantEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 平台 ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 平台名称（如：OpenAI、DeepSeek） */
    private String name;

    /** 平台编码（如：OPENAI, DEEPSEEK, OLLAMA, OPENROUTER, SILICON_FLOW） */
    private String code;

    /** 模型接口协议，与 model_ai_platform.adapter_type 对应。 */
    private String adapterType;

    /** 模型平台 API 地址。 */
    private String baseUrl;

    /** 平台调用凭证；仅在服务端持久化和模型调用链使用。 */
    @ToString.Exclude
    private String apiKey;

    /**
     * 模型调用的默认温度参数。
     */
    private Double temperature;

    /** 默认最大 Token 数 */
    private Integer maxTokens;

    /** 默认最大重试次数 */
    private Integer maxRetries;

    /** 可用模型列表（JSON 数组，如 ["gpt-4o","gpt-4o-mini"]） */
    private String availableModels;

    /** 扩展配置（JSON 对象，用于 Agent 数据源等扩展信息） */
    private String extraConfig;

    /** 是否默认平台（Y/N） */
    private String isDefault;

    /** 备注 */
    private String remark;
}
