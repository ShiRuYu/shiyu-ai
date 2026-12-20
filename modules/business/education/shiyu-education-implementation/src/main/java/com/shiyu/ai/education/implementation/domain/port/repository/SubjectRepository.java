package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.model.SubjectBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学科字典的存取端口：按主键或编码定位、按学段筛选、分页，及增删改。
 * code 是课程、题目等以 subjectCode 引用的键。
 */
public interface SubjectRepository {
    /**
     * 按主键取单个学科。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 学科主键。
     * @return 命中的学科；该租户下不存在时返回 null。
     */
    SubjectBO selectById(TenantId tenantId, Long id);

    /**
     * 按学科编码查学科。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param code 学科编码。
     * @return 命中的学科；该租户下不存在时返回 null。
     */
    SubjectBO selectByCode(TenantId tenantId, String code);

    /**
     * 管理端分页列出学科，按主键倒序。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页学科列表与符合条件的总条数。
     */
    PageData<SubjectBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /**
     * 按适用学段列出学科，学段编码精确匹配。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param gradeLevel 学段编码：K0/K1/K2/K3/ALL。
     * @return 学科列表；该学段无学科时返回空列表。
     */
    List<SubjectBO> selectByGradeLevel(TenantId tenantId, String gradeLevel);

    /**
     * 列出该租户的全部学科，无排序约定。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 学科列表；无学科时返回空列表。
     */
    List<SubjectBO> selectAll(TenantId tenantId);

    /**
     * 新增一条学科记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的学科，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, SubjectBO entity);

    /**
     * 按租户与 entity.id 定位并更新学科字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的学科，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, SubjectBO entity);

    /**
     * 删除该租户下 id 对应的学科。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学科所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的学科主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 判断该租户内是否有课程、教材、题目、资源或考试以 subjectCode 引用该学科编码，供删除学科前校验。
     *
     * @param tenantId 学科所属租户，只统计该租户内的引用。
     * @param code 学科编码。
     * @return 任一引用表存在该编码时为 true。
     */
    boolean existsReferencesByCode(TenantId tenantId, String code);
}
