package com.shiyu.ai.education.implementation.web.request;

import jakarta.validation.constraints.NotBlank;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/** 新建/修改学科的请求体：编码、名称、学段、图标、排序与状态。 */
@Data
public class SubjectRequest implements Serializable {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 学科 ID；新建时不传，修改时以路径 ID 为准。 */
    private Long id;

    /** 学科编码，必填，如 {@code MATH}；课程、教材、题目等以此编码引用学科。 */
    @NotBlank(message = "科目编码不能为空")
    private String code;

    /** 学科名称，必填。 */
    @NotBlank(message = "科目名称不能为空")
    private String name;

    /** 学段标识，可空，与按学段查询的口径一致。 */
    private String gradeLevel;
    /** 图标标识或地址，可空。 */
    private String icon;
    /** 展示排序号，越小越靠前，可空。 */
    private Integer sortOrder;
    /** 状态编码；新建为空默认 1，修改为空保持原值。 */
    private Integer status;
}
