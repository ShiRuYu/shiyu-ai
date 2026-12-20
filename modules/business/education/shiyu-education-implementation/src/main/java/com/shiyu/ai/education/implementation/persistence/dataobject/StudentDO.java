package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * {@code edu_student} 行：学生档案。
 * userId 关联登录账号，studentNo 为学号，grade/gradeLevel/school/className 描述就读信息，
 * parentId 关联家长，learningStyle 为学习风格标签；租户隔离继承自 TenantEntity。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_student")
@AutoMapper(target = StudentBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class StudentDO extends TenantEntity {

    /**
     * 主键（自增），学生档案标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 学生关联的登录账号标识。
     */
    private Long userId;
    /**
     * 学号。
     */
    private String studentNo;
    /**
     * 学生姓名。
     */
    private String name;
    /**
     * 性别（整数编码）。
     */
    private Integer gender;
    /**
     * 出生日期。
     */
    private LocalDate birthDate;
    /**
     * 所在年级（数值）。
     */
    private Integer grade;
    /**
     * 所在学段编码，与学科 gradeLevel 同口径（K0/K1/K2/K3）。
     */
    private String gradeLevel;
    /**
     * 就读学校名称。
     */
    private String school;
    /**
     * 所在班级名称。
     */
    private String className;
    /**
     * 家长的登录账号标识，可为空（未绑定家长）。
     */
    private Long parentId;
    /**
     * 学习风格标签。
     */
    private String learningStyle;
    /**
     * 学生建档时间。
     */
    private LocalDateTime createdAt;
    /**
     * 学生档案的最近更新时间。
     */
    private LocalDateTime updatedAt;
}
