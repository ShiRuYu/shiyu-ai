package com.shiyu.ai.education.implementation.domain.model;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 课程与知识点的关联，可进一步定位到具体小节，sortOrder 为知识点在课程中的呈现顺序。
 * 无独立主键，以 courseId + knowledgeId（及 sectionId）定位。
 */
@Data
public class CourseKnowledgeBO implements Serializable {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 课程。 */
    private Long courseId;

    /** 知识点。 */
    private Long knowledgeId;

    /** 知识点所在小节，未细化到小节时为空。 */
    private Long sectionId;

    /** 呈现顺序，升序排列。 */
    private Integer sortOrder;

    /** 状态：1 正常，0 停用。 */
    private Integer status;
}
