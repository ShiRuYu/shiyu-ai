package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.CourseKnowledgeBO;
import com.shiyu.ai.education.implementation.persistence.mapper.CourseKnowledgeMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课程知识点关联的仓储实现，读写 edu_course_knowledge 并转换为 CourseKnowledgeBO。
 * 按 tenant_id + course_id 取某课程挂载的全部知识点关联，不排序；
 * deleteByCourseId 供删除课程时级联清理其关联（逻辑删除）。
 */
@Component
public class CourseKnowledgeRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .CourseKnowledgeRepository {

    /**
     * edu_course_knowledge 表的数据访问 Mapper。
     */
    @Resource private CourseKnowledgeMapper courseKnowledgeMapper;

    public List<CourseKnowledgeBO> selectByCourseId(TenantId tenantId, Long courseId) {
        return MapstructUtils.convert(
                courseKnowledgeMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("course_id", courseId)),
                CourseKnowledgeBO.class);
    }

    public void deleteByCourseId(TenantId tenantId, Long courseId) {
        courseKnowledgeMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("course_id", courseId));
    }
}
