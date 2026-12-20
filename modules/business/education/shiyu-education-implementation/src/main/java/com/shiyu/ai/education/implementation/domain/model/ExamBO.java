package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 一场考试的定义：学科、年级、时长、总分与开放时间窗。
 * 学生端只看到已发布（status=1）且当前时间在 startTime 与 endTime 之间的考试。
 */
@Data
public class ExamBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 考试名称。 */
    private String name;

    /** 考试类型编码：DAILY_QUIZ/UNIT_TEST/MIDTERM/FINAL/MOCK/AI_GENERATED。 */
    private String type;

    /** 学科编码，对应 SubjectBO.code。 */
    private String subjectCode;

    /** 参考年级。 */
    private Integer grade;

    /** 答题时长，单位分钟。 */
    private Integer durationMin;

    /** 试卷总分，应等于各题分值之和。 */
    private Integer totalScore;

    /** 出卷或负责教师，可为空。 */
    private Long teacherId;

    /** 开考时间。 */
    private LocalDateTime startTime;

    /** 截止时间，学生须在此之前交卷。 */
    private LocalDateTime endTime;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 状态：0 草稿，1 已发布，2 已结束。 */
    private Integer status;
}
