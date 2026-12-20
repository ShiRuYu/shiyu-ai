package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeEvaluationCaseBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_evaluation_case 表映射：空间的检索评测用例，含问题、期望命中的文档标识集与期望答案。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_evaluation_case")
@AutoMapper(target = KnowledgeEvaluationCaseBO.class, reverseConvertGenerate = true)
public class KnowledgeEvaluationCaseDO extends TenantEntity {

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
     * 评测问题。
     */
    private String question;
    /**
     * 期望命中的文档标识集，文本保存。
     */
    private String expectedDocIds;
    /**
     * 期望答案。
     */
    private String expectedAnswer;
}
