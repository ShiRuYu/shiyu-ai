package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeRelationBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_relation 表映射：知识点间有向关系，source_id 指向 target_id，relation_type 区分种类、weight 为关系权重。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table(value = "knowledge_relation")
@AutoMapper(target = KnowledgeRelationBO.class, reverseConvertGenerate = true)
public class KnowledgeRelationDO extends TenantEntity {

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
     * 源知识点标识。
     */
    private Long sourceId;

    /**
     * 目标知识点标识。
     */
    private Long targetId;

    /**
     * 关系类型编码。
     */
    private String relationType;

    /**
     * 关系权重。
     */
    private Double weight;
}
