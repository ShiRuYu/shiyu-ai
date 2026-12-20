package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 难度量表中的一个级别：级别数值、展示标签与该级别的判定说明。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeDifficultyScaleLevelBO extends TenantModel {
    /**
     * 级别主键。
     */
    private Long id;
    /**
     * 所属难度量表标识。
     */
    private Long scaleId;
    /**
     * 级别数值，量表内按此升序排列，数值越大难度越高。
     */
    private Integer level;
    /**
     * 级别展示标签，如「基础」「进阶」。
     */
    private String label;
    /**
     * 该级别的判定说明，如应掌握的知识范围。
     */
    private String description;
}
