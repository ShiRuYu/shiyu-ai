package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.time.LocalDateTime;

/**
 * 考试的存取端口：管理端分页与筛选、学生端可参加考试分页（已发布且在开放时间窗内），及增删改。
 */
public interface ExamRepository {
    /**
     * 按主键取未删除的考试；已删除的考试查不到。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 考试主键。
     * @return 命中的考试；该租户下不存在时返回 null。
     */
    ExamBO selectById(TenantId tenantId, Long id);

    /** 按租户批量读取未删除的考试。 */
    List<ExamBO> selectByIds(TenantId tenantId, List<Long> ids);

    /**
     * 管理端分页列出考试，按主键倒序，不按 status 过滤，草稿与已结束考试也在内。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页考试列表与符合条件的总条数。
     */
    PageData<ExamBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /** 分页查询当前面向该学生年级开放的已发布考试。 */
    PageData<ExamBO> selectAvailable(TenantId tenantId, int grade, String subjectCode,
            LocalDateTime now, int pageNum, int pageSize);

    /**
     * 按学科编码列出考试，不限年级与 status。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param subjectCode 学科编码。
     * @return 考试列表；无匹配时返回空列表。
     */
    List<ExamBO> selectBySubjectCode(TenantId tenantId, String subjectCode);

    /**
     * 列出某教师负责（出卷）的全部考试，不限 status。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param teacherId 教师。
     * @return 考试列表；该教师无考试时返回空列表。
     */
    List<ExamBO> selectByTeacherId(TenantId tenantId, Long teacherId);

    /**
     * 列出该租户的全部考试，无排序约定。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 考试列表；无考试时返回空列表。
     */
    List<ExamBO> selectAll(TenantId tenantId);

    /**
     * 新增一条考试记录，租户以 tenantId 为准写入。
     * 新增时删除标志置为未删除。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的考试，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, ExamBO entity);

    /**
     * 按租户与 entity.id 定位并更新考试字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的考试，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, ExamBO entity);

    /**
     * 删除该租户下 id 对应的考试。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 考试所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的考试主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);
}
