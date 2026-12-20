package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;

/** 新建/修改学习计划的请求体：所属学生、名称、起止日期与状态。 */
@Data
public class StudyPlanRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 学习计划 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 学生 ID，必填，取自请求体而非登录用户；修改时不变更计划归属。 */
    @NotNull(message = "学生ID不能为空")
    private Long studentId;

    /** 计划名称，可空；修改为空保持原值。 */
    private String name;
    /** 计划开始日期，可空。 */
    private LocalDate startDate;
    /** 计划结束日期，可空。 */
    private LocalDate endDate;
    /** 状态数字字符串："0" 进行中、"1" 已完成、"2" 已放弃；新建强制进行中不采纳本字段。 */
    private String status;
}
