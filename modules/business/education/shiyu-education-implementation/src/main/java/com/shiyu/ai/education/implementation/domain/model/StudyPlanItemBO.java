package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 学习计划明细：某一天要学的一个知识点，orderNo 为当天内的顺序，状态见 StudyPlanItemStatus。
 */
@Data
public class StudyPlanItemBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属学习计划。 */
    private Long planId;

    /** 当天要学的知识点。 */
    private Long knowledgeId;

    /** 计划日期。 */
    private LocalDate planDate;

    /** 当天内的顺序，升序排列。 */
    private Integer orderNo;

    /** 状态编码，取值见 StudyPlanItemStatus。 */
    private Integer status;

    /** 状态中文文案，展示用，由上层填充。 */
    private String statusDesc;

    /** 实际完成时间，未完成时为空。 */
    private LocalDateTime completedAt;
}
