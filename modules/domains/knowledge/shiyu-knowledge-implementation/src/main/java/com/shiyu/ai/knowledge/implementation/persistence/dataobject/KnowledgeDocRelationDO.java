package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocRelationBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * knowledge_doc_relation 表映射：文档与知识点之间的关联，doc_id 与 knowledge_id 为两端，relation_type 区分关联种类。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("knowledge_doc_relation")
@AutoMapper(target = KnowledgeDocRelationBO.class, reverseConvertGenerate = true)
public class KnowledgeDocRelationDO extends TenantEntity {
    /**
     * 序列化版本标识。
     */
    private static final long serialVersionUID = 1L;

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
     * 关联文档标识。
     */
    private Long docId;
    /**
     * 关联知识点标识。
     */
    private Long knowledgeId;
    /**
     * 关系类型编码。
     */
    private String relationType;
    /**
     * 关联创建时间。
     */
    private LocalDateTime createTime;
}
