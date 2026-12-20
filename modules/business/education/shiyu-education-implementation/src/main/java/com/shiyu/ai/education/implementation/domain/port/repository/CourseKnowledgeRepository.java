package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.CourseKnowledgeBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 课程与知识点关联的存取端口：按课程取关联，以及删除课程时级联清理其关联。
 */
public interface CourseKnowledgeRepository {
    /**
     * 取某课程挂载的全部知识点关联（含所在小节与 sortOrder），无排序约定，呈现顺序由调用方按 sortOrder 排。
     *
     * @param tenantId 课程知识点关联所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param courseId 课程。
     * @return 关联列表；课程未挂载知识点时返回空列表。
     */
    List<CourseKnowledgeBO> selectByCourseId(TenantId tenantId, Long courseId);

    /**
     * 删除该租户内该课程的全部知识点关联，供删除课程时级联清理其自有组成；本无关联时静默无操作。
     *
     * @param tenantId 课程知识点关联所属租户，只删除该租户内的关联。
     * @param courseId 课程。
     */
    void deleteByCourseId(TenantId tenantId, Long courseId);
}
