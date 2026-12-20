package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.CourseSectionBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.time.LocalDateTime;

/**
 * {@code edu_course_section} 行：课程章下的一节。
 * chapterId 指向所属 CourseChapterDO，orderNo 为节内排序号，
 * contentUrl/videoUrl 为课件与视频地址，durationMin 为视频时长（分钟）。
 */
@Data
@Table("edu_course_section")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = CourseSectionBO.class, reverseConvertGenerate = true)
public class CourseSectionDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键（自增），课程小节标识。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属课程章标识，关联 edu_course_chapter。
     */
    private Long chapterId;
    /**
     * 小节名称。
     */
    private String name;
    /**
     * 小节在所属章内的排序号，升序排列。
     */
    private Integer orderNo;
    /**
     * 小节图文课件的内容地址，与 videoUrl 的视频地址相区分。
     */
    private String contentUrl;
    /**
     * 小节视频地址。
     */
    private String videoUrl;
    /**
     * 视频时长（分钟）。
     */
    private Integer durationMin;
    /**
     * 本节记录的创建时间。
     */
    private LocalDateTime createdAt;
}
