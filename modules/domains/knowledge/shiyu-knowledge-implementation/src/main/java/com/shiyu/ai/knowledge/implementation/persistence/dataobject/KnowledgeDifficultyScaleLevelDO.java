package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDifficultyScaleLevelBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_difficulty_scale_level 表映射：难度量表的一个等级，scale_id 指向量表，level 为等级序号、label 为显示名。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_difficulty_scale_level")
@AutoMapper(target = KnowledgeDifficultyScaleLevelBO.class, reverseConvertGenerate = true)
public class KnowledgeDifficultyScaleLevelDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属难度量表标识。
     */
    private Long scaleId;
    /**
     * 等级序号。
     */
    private Integer level;
    /**
     * 等级显示名。
     */
    private String label;
    /**
     * 该等级的适用说明。
     */
    private String description;
}
