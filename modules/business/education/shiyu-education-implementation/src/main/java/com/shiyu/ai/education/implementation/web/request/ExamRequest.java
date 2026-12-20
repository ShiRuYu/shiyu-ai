package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/** 新建/修改考试的请求体：名称、类型、学科年级、时长总分与起止时间；状态由服务端控制。 */
@Data
public class ExamRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 考试 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 考试名称，必填。 */
    @NotBlank(message = "考试名称不能为空")
    private String name;

    /** 考试类型编码，必填，取值口径与考试 type 字段一致。 */
    @NotBlank(message = "考试类型不能为空")
    private String type;

    /** 学科编码，必填，如 {@code MATH}。 */
    @NotBlank(message = "学科编码不能为空")
    private String subjectCode;

    /** 适用年级数值，必填。 */
    @NotNull(message = "年级不能为空")
    private Integer grade;

    /** 出题/负责教师 ID，可空。 */
    private Long teacherId;

    /** 考试时长（分钟），必填。 */
    @NotNull(message = "考试时长不能为空")
    private Integer durationMin;

    /** 试卷总分，必填。 */
    @NotNull(message = "总分不能为空")
    private Integer totalScore;

    /** 状态编码；新建强制草稿、修改不采纳本字段，传入无效。 */
    private Integer status;

    /** 考试开始时间，可空。 */
    private LocalDateTime startTime;

    /** 考试结束时间，可空。 */
    private LocalDateTime endTime;
}
