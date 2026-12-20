package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.CourseSectionBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 课程小节的存取端口：按章节批量取小节避免逐章查询，以及删除课程时级联清理其小节。
 */
public interface CourseSectionRepository {
    /**
     * 一次取多个课程章节的全部小节，按 orderNo 升序；不同章节的小节混排，调用方按 chapterId 分组。
     *
     * @param tenantId 课程小节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param chapterIds 课程章节主键集合。
     * @return 小节列表；这些章节均无小节时返回空列表。
     */
    List<CourseSectionBO> selectByChapterIds(TenantId tenantId, List<Long> chapterIds);

    /**
     * 删除该租户内这些章节的全部小节，供删除课程时级联清理其自有组成；章节集合为空时静默无操作。
     *
     * @param tenantId 课程小节所属租户，只删除该租户内的小节。
     * @param chapterIds 课程章节主键集合。
     */
    void deleteByChapterIds(TenantId tenantId, List<Long> chapterIds);
}
