package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.CourseChapterBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * {@code edu_course_chapter} 行：课程下的一章，与教材章节 ChapterDO 相互独立。
 * courseId 指向所属课程，orderNo 为章在课程内的排序号，其下小节见 CourseSectionDO。
 */
@Data
@Table("edu_course_chapter")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = CourseChapterBO.class, reverseConvertGenerate = true)
public class CourseChapterDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），课程章标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属课程标识，关联 edu_course。
     */
    private Long courseId;
    /**
     * 章名称，为课程目录的一级标题。
     */
    private String name;
    /**
     * 章在所属课程内的排序号，升序排列。
     */
    private Integer orderNo;
    /**
     * 本章记录的创建时间。
     */
    private LocalDateTime createdAt;
}
