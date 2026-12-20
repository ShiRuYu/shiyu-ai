package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 题目与知识点的关联，weight 表示该题对该知识点的考查权重；
 * 一题关联多个知识点时，weight 最高者为主要知识点。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class QuestionKnowledgeBO extends TenantModel {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 题目。 */
    private Long questionId;
    /** 知识点。 */
    private Long knowledgeId;
    /** 考查权重，越大越能代表该知识点，默认 1.0。 */
    private Double weight;
}
