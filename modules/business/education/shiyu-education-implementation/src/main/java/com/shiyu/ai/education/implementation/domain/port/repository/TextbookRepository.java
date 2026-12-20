package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.model.TextbookBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 教材版本的存取端口：按学科加年级找教材、分页，及增删改；章节树由 ChapterRepository 提供。
 */
public interface TextbookRepository {
    /**
     * 按主键取单本教材。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 教材主键。
     * @return 命中的教材；该租户下不存在时返回 null。
     */
    TextbookBO selectById(TenantId tenantId, Long id);

    /**
     * 管理端分页列出教材，按主键倒序。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页教材列表与符合条件的总条数。
     */
    PageData<TextbookBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /**
     * 按学科与年级列出教材，两者须同时匹配；同一学科年级可有多个出版社版本。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param subjectCode 学科编码。
     * @param grade 年级。
     * @return 教材列表；无匹配时返回空列表。
     */
    List<TextbookBO> selectBySubjectAndGrade(TenantId tenantId, String subjectCode, Integer grade);

    /**
     * 列出该租户的全部教材，无排序约定。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 教材列表；无教材时返回空列表。
     */
    List<TextbookBO> selectAll(TenantId tenantId);

    /**
     * 新增一条教材记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的教材，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, TextbookBO entity);

    /**
     * 按租户与 entity.id 定位并更新教材字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的教材，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, TextbookBO entity);

    /**
     * 删除该租户下 id 对应的教材。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 教材所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的教材主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 判断该租户内是否有章节或课程引用该教材，供删除教材前校验（知识点关联不在此列，删除时级联清理）。
     *
     * @param tenantId 教材所属租户，只统计该租户内的引用。
     * @param id 教材主键。
     * @return 存在章节或课程引用时为 true。
     */
    boolean existsReferences(TenantId tenantId, Long id);
}
