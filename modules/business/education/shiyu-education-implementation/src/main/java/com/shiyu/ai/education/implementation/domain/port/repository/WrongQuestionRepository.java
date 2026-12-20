package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.education.implementation.domain.model.WrongQuestionBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 错题本的存取端口：按学生列错题、按学生加题目定位单条（答题后更新连续答对次数用），及增删改。
 */
public interface WrongQuestionRepository {
    /**
     * 按主键取单条错题记录。
     *
     * @param tenantId 错题条目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 错题条目主键。
     * @return 命中的错题条目；该租户下不存在时返回 null。
     */
    WrongQuestionBO selectById(TenantId tenantId, Long id);

    /**
     * 列出该学生的全部错题条目，含已攻克（status=0）的，无排序约定。
     *
     * @param tenantId 错题条目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @return 错题列表；错题本为空时返回空列表。
     */
    List<WrongQuestionBO> selectByStudentId(TenantId tenantId, Long studentId);

    /**
     * 定位该学生对某道题的错题条目，供再次作答后更新连续答对次数。尚未入册时返回 null。
     *
     * @param tenantId 错题条目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param studentId 学生。
     * @param questionId 题目。
     * @return 错题条目；未入册时返回 null。
     */
    WrongQuestionBO selectByStudentAndQuestion(TenantId tenantId, Long studentId, Long questionId);

    /**
     * 新增一条错题条目记录，租户以 tenantId 为准写入。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 错题条目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的错题条目，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, WrongQuestionBO entity);

    /**
     * 按租户与 entity.id 定位并更新错题条目字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 错题条目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的错题条目，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, WrongQuestionBO entity);

    /**
     * 删除该租户下 id 对应的错题条目。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 错题条目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的错题条目主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);
}
