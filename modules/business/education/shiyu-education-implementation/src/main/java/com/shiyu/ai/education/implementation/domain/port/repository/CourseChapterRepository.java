package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.CourseChapterBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 课程章节目录的存取端口：按课程取目录，以及删除课程时级联清理其章节。
 */
public interface CourseChapterRepository {
    /**
     * 取某课程的全部章节，按 orderNo 升序，即课程目录顺序。
     *
     * @param tenantId 课程章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param courseId 课程。
     * @return 章节列表；课程尚无章节时返回空列表。
     */
    List<CourseChapterBO> selectByCourseId(TenantId tenantId, Long courseId);

    /**
     * 删除该租户内该课程的全部章节，供删除课程时级联清理其自有组成；本无章节时静默无操作。
     *
     * @param tenantId 课程章节所属租户，只删除该租户内的章节。
     * @param courseId 课程。
     */
    void deleteByCourseId(TenantId tenantId, Long courseId);
}
