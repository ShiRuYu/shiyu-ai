package com.shiyu.ai.model.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.model.implementation.domain.model.AiModelBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * AI 模型表 model_ai_model 的持久化对象，与 AiModelBO 双向同名映射；租户、状态、删除标记等公共字段继承自 TenantEntity。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "model_ai_model")
@AutoMapper(target = AiModelBO.class, reverseConvertGenerate = true)
public class AiModelDO extends TenantEntity {

    /**
     * 序列化版本号。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 模型 ID */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /** 所属平台 ID */
    private Long platformId;

    /** 模型名称（如：gpt-4o, deepseek-v4-flash） */
    private String modelName;

    /** 模型显示名称 */
    private String displayName;

    /** 模型描述 */
    private String description;

    /** 模型级参数覆盖（JSON 对象，如 {"temperature":0.5,"maxTokens":8192}） */
    private String modelConfig;

    /** 是否默认模型（Y/N，每个平台只有一个默认） */
    private String isDefault;

    /** 排序 */
    private Integer sort;
}
