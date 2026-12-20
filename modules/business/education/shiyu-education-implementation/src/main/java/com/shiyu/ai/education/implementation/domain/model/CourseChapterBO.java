package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 课程内的章节（区别于教材的 ChapterBO），按 orderNo 升序构成课程目录的一级。
 */
@Data
public class CourseChapterBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属课程。 */
    private Long courseId;

    /** 章节名称。 */
    private String name;

    /** 在课程内的顺序，升序排列。 */
    private Integer orderNo;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
