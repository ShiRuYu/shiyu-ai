package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * knowledge_base 表映射：空间内的知识点，含编码、名称、分类、标签与难度值/难度等级。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table(value = "knowledge_base")
@AutoMapper(target = KnowledgeBO.class, reverseConvertGenerate = true)
public class KnowledgeDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属知识空间标识。
     */
    private Long spaceId;

    /**
     * 知识点编码，租户内按编码定位。
     */
    private String code;

    /**
     * 知识点名称。
     */
    private String name;

    /**
     * 知识点描述。
     */
    private String description;

    /**
     * 难度值。
     */
    private Integer difficulty;

    /**
     * 难度等级。
     */
    private Integer difficultyLevel;

    /**
     * 分类。
     */
    private String category;

    /**
     * 标签文本。
     */
    private String tags;
}
