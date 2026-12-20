package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.CourseBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * {@code edu_course} 行：一门课程。
 * subjectCode/grade 标识学科与年级，textbookId/teacherId 分别关联教材与授课教师，
 * totalHours 为总课时，viewCount 为累计浏览量；上下架与逻辑删除走继承的 status/delFlag。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("edu_course")
@AutoMapper(target = CourseBO.class, reverseConvertGenerate = true)
@SuppressWarnings("serial")
public class CourseDO extends TenantEntity {

    /**
     * 主键（自增），课程标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 课程名称。
     */
    private String name;
    /**
     * 课程简介。
     */
    private String description;
    /**
     * 课程所属学科编码，对应 edu_subject.code。
     */
    private String subjectCode;
    /**
     * 课程适用年级（数值）。
     */
    private Integer grade;
    /**
     * 关联教材标识，指向 edu_textbook。
     */
    private Long textbookId;
    /**
     * 授课教师标识，关联 edu_teacher，可为空（未指定授课教师）。
     */
    private Long teacherId;
    /**
     * 课程封面图地址。
     */
    private String coverUrl;
    /**
     * 课程总课时数。
     */
    private Integer totalHours;
    /**
     * 课程累计浏览量。
     */
    private Long viewCount;
    /**
     * 课程记录的创建时间。
     */
    private LocalDateTime createdAt;
    /**
     * 课程记录的最近更新时间。
     */
    private LocalDateTime updatedAt;
}
