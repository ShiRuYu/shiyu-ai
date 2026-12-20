package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/**
 * 学习计划：学生围绕目标知识点在 startDate 到 endDate 期间的安排，每日明细见 StudyPlanItemBO。
 * 状态见 StudyPlanStatus，进行中为 0。
 */
@Data
public class StudyPlanBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 计划所属学生。 */
    private Long studentId;

    /** 目标知识点，可为空。 */
    private Long targetKnowledgeId;

    /** 计划名称。 */
    private String name;

    /** 状态编码，取值见 StudyPlanStatus。 */
    private Integer status;

    /** 状态中文文案，展示用，由上层填充。 */
    private String statusDesc;

    /** 计划开始日期。 */
    private LocalDate startDate;

    /** 计划结束日期。 */
    private LocalDate endDate;
}
