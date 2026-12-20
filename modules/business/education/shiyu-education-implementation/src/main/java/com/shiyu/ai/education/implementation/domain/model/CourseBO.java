package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 课程主体，按学科编码与年级归类，可绑定配套教材与授课教师。
 * status 决定学生目录可见性：只有已发布（1）且未删除的课程对学生可见。
 */
@Data
public class CourseBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 课程名称。 */
    private String name;

    /** 课程简介。 */
    private String description;

    /** 学科编码，对应 SubjectBO.code。 */
    private String subjectCode;

    /** 适用年级。 */
    private Integer grade;

    /** 配套教材，可为空。 */
    private Long textbookId;

    /** 授课教师，可为空。 */
    private Long teacherId;

    /** 封面图地址。 */
    private String coverUrl;

    /** 总课时数。 */
    private Integer totalHours;

    /** 累计浏览次数。 */
    private Long viewCount;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 最近更新时间。 */
    private LocalDateTime updatedAt;

    /** 状态：0 草稿，1 已发布，2 已下线。 */
    private Integer status;
}
