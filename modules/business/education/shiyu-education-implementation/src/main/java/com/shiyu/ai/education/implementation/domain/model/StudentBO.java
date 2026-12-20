package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 学生档案：userId 关联登录账号，parentId 关联家长账号；
 * grade 为年级数值，gradeLevel 为学段编码。
 */
@Data
public class StudentBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属租户。 */
    private Long tenantId;

    /** 关联的登录用户。 */
    private Long userId;

    /** 学号。 */
    private String studentNo;

    /** 姓名。 */
    private String name;

    /** 性别：1 男，2 女。 */
    private Integer gender;

    /** 出生日期。 */
    private LocalDate birthDate;

    /** 年级，取值 0-12。 */
    private Integer grade;

    /** 学段编码：K0/K1/K2/K3。 */
    private String gradeLevel;

    /** 学校。 */
    private String school;

    /** 班级名称。 */
    private String className;

    /** 家长的登录用户。 */
    private Long parentId;

    /** 学习风格：visual/auditory/kinesthetic。 */
    private String learningStyle;

    /** 建档时间。 */
    private LocalDateTime createdAt;

    /** 最近更新时间。 */
    private LocalDateTime updatedAt;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
