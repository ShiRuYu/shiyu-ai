package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * {@code edu_exam} 行：一场考试的定义，不含作答记录。
 * subjectCode/grade 标识学科与年级，durationMin 为限时分钟数、totalScore 为满分，
 * startTime/endTime 为开放窗口；大题与题目编排见 ExamSectionDO/ExamQuestionDO。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_exam")
@AutoMapper(target = ExamBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class ExamDO extends TenantEntity {

    /**
     * 主键（自增），考试标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 考试名称。
     */
    private String name;
    /**
     * 考试类型编码，取值见 ExamType（DAILY_QUIZ 随堂测验/UNIT_TEST 单元测试/MIDTERM 期中考试/FINAL 期末考试/MOCK 模拟考试/AI_GENERATED AI 组卷）。
     */
    private String type;
    /**
     * 考试所属学科编码，对应 edu_subject.code。
     */
    private String subjectCode;
    /**
     * 考试适用年级（数值）。
     */
    private Integer grade;
    /**
     * 考试限时（分钟）。
     */
    private Integer durationMin;
    /**
     * 试卷满分。
     */
    private Integer totalScore;
    /**
     * 出卷/负责教师标识，关联 edu_teacher，可为空（未指定负责教师）。
     */
    private Long teacherId;
    /**
     * 考试开放开始时间。
     */
    private LocalDateTime startTime;
    /**
     * 考试开放结束时间。
     */
    private LocalDateTime endTime;
    /**
     * 考试记录的创建时间。
     */
    private LocalDateTime createdAt;
}
