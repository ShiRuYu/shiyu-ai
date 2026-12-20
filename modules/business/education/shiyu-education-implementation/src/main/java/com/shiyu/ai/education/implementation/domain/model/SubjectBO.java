package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 学科字典：code 被课程、题目、教材、考试以 subjectCode 引用，
 * gradeLevel 限定适用学段，ALL 表示全学段。
 */
@Data
public class SubjectBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 学科编码，跨表引用键，如数学的编码。 */
    private String code;

    /** 学科名称。 */
    private String name;

    /** 适用学段：K0/K1/K2/K3/ALL。 */
    private String gradeLevel;

    /** 图标地址或标识。 */
    private String icon;

    /** 展示排序，升序排列。 */
    private Integer sortOrder;

    /** 状态：0 禁用，1 启用。 */
    private Integer status;
}
