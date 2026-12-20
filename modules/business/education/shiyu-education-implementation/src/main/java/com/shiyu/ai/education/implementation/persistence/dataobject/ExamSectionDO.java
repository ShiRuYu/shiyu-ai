package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ExamSectionBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * {@code edu_exam_section} 行：考试中的一个大题（如选择题、填空题部分）。
 * examId 指向所属考试，orderNo 为大题顺序，scorePerQ 为该大题每题默认分值；
 * 大题下的题目见 ExamQuestionDO。
 */
@Data
@Table("edu_exam_section")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = ExamSectionBO.class, reverseConvertGenerate = true)
public class ExamSectionDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），大题标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属考试标识，关联 edu_exam。
     */
    private Long examId;
    /**
     * 大题名称，如「选择题」「填空题」。
     */
    private String name;
    /**
     * 大题在试卷中的排序号，升序排列。
     */
    private Integer orderNo;
    /**
     * 该大题每题的默认分值，单题实际分值见 ExamQuestionDO.score。
     */
    private BigDecimal scorePerQ;
    /**
     * 本大题记录的创建时间。
     */
    private LocalDateTime createdAt;
}
