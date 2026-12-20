package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 课程章节下的小节，承载具体学习内容（图文或视频），按 orderNo 在章内升序排列。
 */
@Data
public class CourseSectionBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 主键。 */
    private Long id;

    /** 所属课程章节（CourseChapterBO 的主键）。 */
    private Long chapterId;

    /** 小节名称。 */
    private String name;

    /** 在章节内的顺序，升序排列。 */
    private Integer orderNo;

    /** 图文内容地址。 */
    private String contentUrl;

    /** 视频地址。 */
    private String videoUrl;

    /** 预计学习时长，单位分钟。 */
    private Integer durationMin;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
