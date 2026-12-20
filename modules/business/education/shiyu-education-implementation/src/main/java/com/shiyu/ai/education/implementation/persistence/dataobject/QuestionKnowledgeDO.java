package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.QuestionKnowledgeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * {@code edu_question_knowledge} 行：题目与知识点的关联，无独立主键。
 * questionId + knowledgeId 构成关联，weight 为该知识点在这道题中的权重，
 * 权重最高者视为题目的主知识点。
 */
@Data
@Table("edu_question_knowledge")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = QuestionKnowledgeBO.class, reverseConvertGenerate = true)
public class QuestionKnowledgeDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 题目标识，关联 edu_question，与 knowledgeId 构成关联。
     */
    private Long questionId;
    /**
     * 知识点标识，与 questionId 构成关联。
     */
    private Long knowledgeId;
    /**
     * 该知识点在这道题中的考查权重，越大越能代表该知识点（默认 1.0），权重最高者为主知识点。
     */
    private Double weight;
}
