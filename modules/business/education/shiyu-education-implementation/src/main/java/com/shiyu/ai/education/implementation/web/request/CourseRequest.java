package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改课程的请求体：名称、学科年级、关联教材与教师、课时与状态。 */
@Data
public class CourseRequest implements Serializable {

    /** 课程 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 课程名称，必填。 */
    @NotBlank(message = "课程名称不能为空")
    private String name;

    /** 学科编码，如 {@code MATH}，与学科字典的 code 对应。 */
    private String subjectCode;
    /** 适用年级数值。 */
    private Integer grade;
    /** 课程简介。 */
    private String description;
    /** 封面图地址。 */
    private String coverUrl;
    /** 关联教材 ID，可空。 */
    private Long textbookId;
    /** 授课教师 ID，可空。 */
    private Long teacherId;
    /** 总课时数。 */
    private Integer totalHours;
    /** 状态编码；新建为空默认 1，修改为空保持原值。 */
    private Integer status;
}
