package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.AchievementBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学生成就记录的存取端口：按学生列出已获得成就，以及新增解锁记录。
 */
public interface AchievementRepository {
    /**
     * 列出该学生已获得的全部成就，按获得时间倒序，最近解锁的在前。
     *
     * @param tenantId 成就记录所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 成就列表；尚未获得任何成就时返回空列表。
     */
    List<AchievementBO> selectByStudent(TenantId tenantId, Long studentId);

    /**
     * 新增一条成就记录记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 a.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 成就记录所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param a 待新增的成就记录，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, AchievementBO a);
}
