package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDifficultyScaleBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_difficulty_scale 表映射：难度量表定义，level_count 为等级总数，等级明细见 KnowledgeDifficultyScaleLevelDO。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_difficulty_scale")
@AutoMapper(target = KnowledgeDifficultyScaleBO.class, reverseConvertGenerate = true)
public class KnowledgeDifficultyScaleDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 难度量表编码。
     */
    private String code;
    /**
     * 难度量表名称。
     */
    private String name;
    /**
     * 难度量表描述。
     */
    private String description;
    /**
     * 量表等级总数。
     */
    private Integer levelCount;
}
