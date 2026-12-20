package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改学生档案的请求体：姓名、关联平台用户、学号、年级学段与学校班级。 */
@Data
public class StudentRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 学生 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 学生姓名，必填。 */
    @NotBlank(message = "学生姓名不能为空")
    private String name;

    /** 关联的平台用户 ID，必填；{@code /students/me} 即按此关联查本人档案。 */
    @NotNull(message = "用户ID不能为空")
    private Long userId;

    /** 学号，可空。 */
    private String studentNo;

    /** 年级数值，必填。 */
    @NotNull(message = "年级不能为空")
    private Integer grade;

    /** 学段标识，可空，与学科 gradeLevel 同口径。 */
    private String gradeLevel;
    /** 学校名称，可空。 */
    private String school;
    /** 班级名称，可空。 */
    private String className;
    /** 状态编码；新建为空默认 1，修改为空保持原值。 */
    private Integer status;
}
