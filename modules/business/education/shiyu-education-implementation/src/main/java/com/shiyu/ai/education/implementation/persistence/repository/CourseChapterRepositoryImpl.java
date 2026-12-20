package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.CourseChapterBO;
import com.shiyu.ai.education.implementation.persistence.mapper.CourseChapterMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课程章节的仓储实现，读写 edu_course_chapter 并转换为 CourseChapterBO。
 * 按 tenant_id + course_id 取某课程的全部章并按 order_no 升序；
 * deleteByCourseId 供删除课程时级联清理其章节（逻辑删除）。
 */
@Component
public class CourseChapterRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .CourseChapterRepository {

    /**
     * edu_course_chapter 表的数据访问 Mapper。
     */
    @Resource private CourseChapterMapper courseChapterMapper;

    public List<CourseChapterBO> selectByCourseId(TenantId tenantId, Long courseId) {
        return MapstructUtils.convert(
                courseChapterMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .eq("course_id", courseId)
                                .orderBy("order_no", true)),
                CourseChapterBO.class);
    }

    public void deleteByCourseId(TenantId tenantId, Long courseId) {
        courseChapterMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .eq("course_id", courseId));
    }
}
