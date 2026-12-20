package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学习计划的存取端口：按学生列计划（新建在前）、只取进行中计划，及计划的增删改。
 */
public interface StudyPlanRepository {
    /**
     * 按主键取单个学习计划。
     *
     * @param tenantId 学习计划所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 学习计划主键。
     * @return 命中的学习计划；该租户下不存在时返回 null。
     */
    StudyPlanBO selectById(TenantId tenantId, Long id);

    /**
     * 列出该学生的全部学习计划，按创建时间倒序，不限 status。
     *
     * @param tenantId 学习计划所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 计划列表；该学生无计划时返回空列表。
     */
    List<StudyPlanBO> selectByStudentId(TenantId tenantId, Long studentId);

    /**
     * 列出该学生进行中（status 为 ACTIVE，即 0）的学习计划。
     *
     * @param tenantId 学习计划所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 进行中计划列表；无进行中计划时返回空列表。
     */
    List<StudyPlanBO> selectActiveByStudent(TenantId tenantId, Long studentId);

    /**
     * 新增一条学习计划记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 学习计划所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的学习计划，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, StudyPlanBO entity);

    /**
     * 按租户与 entity.id 定位并更新学习计划字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学习计划所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的学习计划，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, StudyPlanBO entity);

    /**
     * 删除该租户下 id 对应的学习计划。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 学习计划所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的学习计划主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);
}
