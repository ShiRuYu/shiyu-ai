package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 试卷大题（如选择题大题），scorePerQ 为该大题每题的默认分值，单题实际分值见 ExamQuestionBO.score。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ExamSectionBO extends TenantModel {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属考试。 */
    private Long examId;
    /** 大题名称，如“选择题”。 */
    private String name;
    /** 大题在试卷中的顺序，升序排列。 */
    private Integer orderNo;
    /** 该大题每题的默认分值。 */
    private BigDecimal scorePerQ;
    /** 创建时间。 */
    private LocalDateTime createdAt;
}
