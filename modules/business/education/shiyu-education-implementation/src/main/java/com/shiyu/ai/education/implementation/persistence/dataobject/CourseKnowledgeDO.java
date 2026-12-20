package com.shiyu.ai.education.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.education.implementation.domain.model.CourseKnowledgeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * {@code edu_course_knowledge} 行：课程小节与知识点的关联，无独立主键。
 * courseId + sectionId 定位小节、knowledgeId 指向知识点，sortOrder 为知识点在小节内的排序号。
 */
@Data
@Table("edu_course_knowledge")
@EqualsAndHashCode(callSuper = true)
@AutoMapper(target = CourseKnowledgeBO.class, reverseConvertGenerate = true)
public class CourseKnowledgeDO extends TenantEntity {

    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 课程标识，关联 edu_course，与 sectionId、knowledgeId 共同构成关联。
     */
    private Long courseId;
    /**
     * 知识点标识，与 courseId、sectionId 共同构成关联。
     */
    private Long knowledgeId;
    /**
     * 知识点所在的课程小节标识，关联 edu_course_section；未细化到小节时为空。
     */
    private Long sectionId;
    /**
     * 知识点在小节内的排序号。
     */
    private Integer sortOrder;
}
