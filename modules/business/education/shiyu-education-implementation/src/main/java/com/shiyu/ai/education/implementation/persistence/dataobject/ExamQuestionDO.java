package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ExamQuestionBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.math.BigDecimal;

/**
 * {@code edu_exam_question} 行：题目编入考试大题的关联。
 * examId + sectionId 定位大题，questionId 指向题库题目，
 * orderNo 为大题内题序，score 为该题在本次考试中的分值。
 */
@Data
@Table("edu_exam_question")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = ExamQuestionBO.class, reverseConvertGenerate = true)
public class ExamQuestionDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），本题编排记录的标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属考试标识，关联 edu_exam。
     */
    private Long examId;
    /**
     * 所属大题标识，关联 edu_exam_section（非课程小节）。
     */
    private Long sectionId;
    /**
     * 所选题目标识，关联 edu_question。
     */
    private Long questionId;
    /**
     * 本题在所属大题内的题序，升序排列。
     */
    private Integer orderNo;
    /**
     * 本题在本次考试中的满分分值。
     */
    private BigDecimal score;
}
