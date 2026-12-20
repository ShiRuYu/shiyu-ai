package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.ChapterBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 教材章节树的存取端口：按教材或父章节取同级节点（均按 chapterOrder 升序），及章节的增删改。
 */
public interface ChapterRepository {
    /**
     * 按主键取单个教材章节。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 教材章节主键。
     * @return 命中的教材章节；该租户下不存在时返回 null。
     */
    ChapterBO selectById(TenantId tenantId, Long id);

    /**
     * 取某教材的全部章节（含各层级），按 chapterOrder 升序；组装成树由调用方按 parentId 拼装。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param textbookId 教材。
     * @return 该教材的章节列表；无章节时返回空列表。
     */
    List<ChapterBO> selectByTextbookId(TenantId tenantId, Long textbookId);

    /**
     * 列出该租户全部教材的章节，不限教材，无排序约定。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 章节列表；无章节时返回空列表。
     */
    List<ChapterBO> selectAll(TenantId tenantId);

    /**
     * 取某教材的根章节（parentId 为 0），按 chapterOrder 升序。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param textbookId 教材。
     * @return 根章节列表；无根章节时返回空列表。
     */
    List<ChapterBO> selectRootChapters(TenantId tenantId, Long textbookId);

    /**
     * 取某章节的直接子章节（不含孙级），按 chapterOrder 升序。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param parentId 父章节。
     * @return 子章节列表；无子章节时返回空列表。
     */
    List<ChapterBO> selectByParentId(TenantId tenantId, Long parentId);

    /**
     * 新增一条教材章节记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的教材章节，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, ChapterBO entity);

    /**
     * 按租户与 entity.id 定位并更新教材章节字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的教材章节，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, ChapterBO entity);

    /**
     * 删除该租户下 id 对应的教材章节。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 教材章节所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的教材章节主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);
}
