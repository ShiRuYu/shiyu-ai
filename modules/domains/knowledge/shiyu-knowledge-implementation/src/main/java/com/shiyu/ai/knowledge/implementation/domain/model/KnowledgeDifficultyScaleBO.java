package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 难度量表：一套命名的难度分级体系（如五级量表），知识空间引用一套量表后，
 * 其知识点的难度等级按该量表的级别解释；具体级别见 KnowledgeDifficultyScaleLevelBO。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeDifficultyScaleBO extends TenantModel {
    /**
     * 难度量表主键。
     */
    private Long id;
    /**
     * 量表编码。
     */
    private String code;
    /**
     * 量表名称。
     */
    private String name;
    /**
     * 量表说明，如适用学科或分级依据。
     */
    private String description;
    /**
     * 量表包含的级别数量。
     */
    private Integer levelCount;
}
