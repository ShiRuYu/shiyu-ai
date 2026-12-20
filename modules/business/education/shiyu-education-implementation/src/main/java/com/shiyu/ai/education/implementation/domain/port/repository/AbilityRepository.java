package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 学生知识点能力画像的存取端口：按学生加知识点定位单条、按学生列出全部，及新增与更新。
 */
public interface AbilityRepository {
    /**
     * 查某学生在某知识点上的六维能力画像。尚无记录（未学过或未评估）时返回 null，调用方据此决定是否新建。
     *
     * @param tenantId 能力画像所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @param knowledgeId 知识点。
     * @return 该知识点的能力画像；无记录时返回 null。
     */
    AbilityBO selectByStudentAndKnowledge(TenantId tenantId, Long studentId, Long knowledgeId);

    /**
     * 列出该学生全部知识点的能力画像，无排序约定。
     *
     * @param tenantId 能力画像所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 能力画像列表；无记录时返回空列表。
     */
    List<AbilityBO> selectByStudent(TenantId tenantId, Long studentId);

    /**
     * 新增一条能力画像记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 ability.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 能力画像所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param ability 待新增的能力画像，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, AbilityBO ability);

    /**
     * 按租户与 ability.id 定位并更新能力画像字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 能力画像所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param ability 待更新的能力画像，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, AbilityBO ability);
}
