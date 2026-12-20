package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 落库的复习任务：某学生在 reviewDate 对某知识点进行第 reviewRound 轮复习，
 * 状态流转见 ReviewTaskStatus。与 ReviewScheduler 生成的未落库计划一一对应。
 * 幂等去重键为租户 + studentId + knowledgeId + reviewDate：同键重复生成只保留一条，
 * 由仓储新增时判重（表上暂无唯一约束）。
 */
@Data
public class ReviewTaskBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 要复习的学生。 */
    private Long studentId;

    /** 要复习的知识点。 */
    private Long knowledgeId;

    /** 本次复习所用题目，可为空。 */
    private Long questionId;

    /** 状态编码，取值见 ReviewTaskStatus。 */
    private Integer status;

    /** 状态中文文案，展示用，由上层填充。 */
    private String statusDesc;

    /** 到期复习日期。 */
    private LocalDate reviewDate;

    /** 复习轮次，取值 1-6。 */
    private Integer reviewRound;

    /** 复习得分，未完成时为空。 */
    private Double resultScore;

    /** 实际完成时间，未完成时为空。 */
    private LocalDateTime completedAt;
}
