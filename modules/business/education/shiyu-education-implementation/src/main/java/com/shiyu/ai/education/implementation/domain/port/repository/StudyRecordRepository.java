package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学习记录的存取端口：按学生或知识点回溯记录（最新在前）、
 * 练习提交的幂等查询与能力分析抢占，以及新增记录。
 */
public interface StudyRecordRepository {
    /**
     * 列出该学生的全部学习记录，按产生时间倒序。
     *
     * @param tenantId 学习记录所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 记录列表；无记录时返回空列表。
     */
    List<StudyRecordBO> selectByStudent(TenantId tenantId, Long studentId);

    /** 根据租户、学生和幂等键查询练习提交记录。 */
    StudyRecordBO selectBySubmissionKey(TenantId tenantId, Long studentId, String key);

    /** 读取当前租户已评分的学习记录。 */
    StudyRecordBO selectById(TenantId tenantId, Long id);

    /** 原子地标记可信记录，确保其仅用于一次能力更新。 */
    int claimAnalysis(TenantId tenantId, Long studentId, Long id);

    /**
     * 列出该学生对某知识点的学习记录，按产生时间倒序。
     *
     * @param tenantId 学习记录所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @param knowledgeId 知识点。
     * @return 记录列表；该知识点无记录时返回空列表。
     */
    List<StudyRecordBO> selectByStudentAndKnowledge(
            TenantId tenantId, Long studentId, Long knowledgeId);

    /**
     * 新增一条学习记录记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 record.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 学习记录所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param record 待新增的学习记录，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, StudyRecordBO record);

    /**
     * 判断该租户内是否存在带此幂等键的学习记录，供删除课程前核查开课标记等历史引用。
     *
     * @param tenantId 学习记录所属租户，只核查该租户内的记录。
     * @param key 幂等键，如开课标记 {@code course-start:<courseId>}。
     * @return 存在带此键的未删记录时为 true。
     */
    boolean existsBySubmissionKey(TenantId tenantId, String key);
}
