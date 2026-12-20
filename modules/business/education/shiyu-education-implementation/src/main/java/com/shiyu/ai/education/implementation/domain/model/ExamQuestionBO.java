package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.math.BigDecimal;

/**
 * 试卷选题关联：某大题下选了哪道题、排第几、本题满分多少。
 * 各题 score 之和应等于 ExamBO.totalScore，发布校验要求每题 score 大于 0。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ExamQuestionBO extends TenantModel {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属考试。 */
    private Long examId;
    /** 所属大题（ExamSectionBO 的主键）。 */
    private Long sectionId;
    /** 所选题目。 */
    private Long questionId;
    /** 在本大题内的题序。 */
    private Integer orderNo;
    /** 本题满分分值。 */
    private BigDecimal score;
}
