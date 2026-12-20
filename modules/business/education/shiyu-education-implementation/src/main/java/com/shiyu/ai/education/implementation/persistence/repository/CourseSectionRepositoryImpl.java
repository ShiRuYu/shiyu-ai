package com.shiyu.ai.education.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.CourseSectionBO;
import com.shiyu.ai.education.implementation.persistence.mapper.CourseSectionMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课程小节的仓储实现，读写 edu_course_section 并转换为 CourseSectionBO。
 * 按 tenant_id + chapter_id IN (chapterIds) 批量取多个章下的小节并按 order_no 升序；
 * deleteByChapterIds 供删除课程时级联清理其小节（逻辑删除），章节集合为空时不发查询。
 */
@Component
public class CourseSectionRepositoryImpl
        implements com.shiyu.ai.education.implementation.domain.port.repository
                .CourseSectionRepository {

    /**
     * edu_course_section 表的数据访问 Mapper。
     */
    @Resource private CourseSectionMapper courseSectionMapper;

    public List<CourseSectionBO> selectByChapterIds(TenantId tenantId, List<Long> chapterIds) {
        return MapstructUtils.convert(
                courseSectionMapper.selectListByQuery(
                        QueryWrapper.create()
                                .eq("tenant_id", tenantId.value())
                                .in("chapter_id", chapterIds)
                                .orderBy("order_no", true)),
                CourseSectionBO.class);
    }

    public void deleteByChapterIds(TenantId tenantId, List<Long> chapterIds) {
        if (chapterIds == null || chapterIds.isEmpty()) {
            return;
        }
        courseSectionMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq("tenant_id", tenantId.value())
                        .in("chapter_id", chapterIds));
    }
}
