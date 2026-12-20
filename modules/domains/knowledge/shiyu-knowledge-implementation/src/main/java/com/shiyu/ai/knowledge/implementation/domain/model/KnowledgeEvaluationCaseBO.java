package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识检索评测用例：一个评测问题及其期望命中的文档与期望答案，
 * 用于度量某空间检索召回是否命中预期文档。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeEvaluationCaseBO extends TenantModel {
    /**
     * 评测用例主键。
     */
    private Long id;
    /**
     * 所属知识空间标识，评测只在该空间内检索。
     */
    private Long spaceId;
    /**
     * 评测问题文本。
     */
    private String question;
    /**
     * 期望命中的文档标识集合的文本形式，评测时解析为标识集合比对召回结果。
     */
    private String expectedDocIds;
    /**
     * 期望答案文本。
     */
    private String expectedAnswer;
}
