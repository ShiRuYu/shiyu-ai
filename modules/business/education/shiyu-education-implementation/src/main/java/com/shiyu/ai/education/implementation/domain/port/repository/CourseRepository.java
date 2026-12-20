package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.model.CourseBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 课程的存取端口：管理端分页与筛选、学生目录分页（仅已发布且未删除）分开提供，另含增删改。
 */
public interface CourseRepository {
    /**
     * 按主键取未删除的课程；已删除的课程查不到。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 课程主键。
     * @return 命中的课程；该租户下不存在时返回 null。
     */
    CourseBO selectById(TenantId tenantId, Long id);

    /**
     * 管理端分页列出课程，按主键倒序，不按 status 过滤，草稿与下线课程也在内。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页课程列表与符合条件的总条数。
     */
    PageData<CourseBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /** 分页查询学生课程目录中可见的课程。 */
    PageData<CourseBO> selectCatalogPage(TenantId tenantId, String subjectCode,
            Integer grade, int pageNum, int pageSize);

    /**
     * 按学科编码列出课程，不限年级与 status。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param subjectCode 学科编码。
     * @return 课程列表；无匹配时返回空列表。
     */
    List<CourseBO> selectBySubjectCode(TenantId tenantId, String subjectCode);

    /**
     * 按适用年级列出课程，不限学科与 status。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param grade 年级。
     * @return 课程列表；无匹配时返回空列表。
     */
    List<CourseBO> selectByGrade(TenantId tenantId, Integer grade);

    /**
     * 列出该租户的全部课程，无排序约定。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 课程列表；无课程时返回空列表。
     */
    List<CourseBO> selectAll(TenantId tenantId);

    /**
     * 新增一条课程记录，租户以 tenantId 为准写入。
     * 新增时删除标志置为未删除。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的课程，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, CourseBO entity);

    /**
     * 按租户与 entity.id 定位并更新课程字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的课程，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, CourseBO entity);

    /**
     * 删除该租户下 id 对应的课程。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 课程所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的课程主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);
}
