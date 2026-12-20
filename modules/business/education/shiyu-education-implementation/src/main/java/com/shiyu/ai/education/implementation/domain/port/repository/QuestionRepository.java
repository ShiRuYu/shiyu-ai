package com.shiyu.ai.education.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 题库的存取端口：按知识点、学科年级、难度、题型筛选题目，递增使用次数，及增删改。
 * 本端口返回完整题目（含答案与解析），答案对学生的保密由上层按 purpose 控制。
 */
public interface QuestionRepository {
    /** 返回当前租户题目关联的主要有效知识点标识。 */
    Long primaryKnowledgeId(TenantId tenantId, Long questionId);

    /** 按知识点取题：只返回关联了该知识点的有效题目。 */
    List<QuestionBO> selectByKnowledgeId(TenantId tenantId, Long knowledgeId);
    /**
     * 按主键取未删除的完整题目（含答案与解析）；已删除的题目查不到。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 题目主键。
     * @return 命中的题目；该租户下不存在时返回 null。
     */
    QuestionBO selectById(TenantId tenantId, Long id);

    /**
     * 按标识批量查询当前租户未删除的题目，空标识集合不访问数据库。
     *
     * @param tenantId 题目所属租户标识。
     * @param ids 待查询的题目标识集合。
     * @return 实际存在的题目集合，顺序不作保证。
     */
    List<QuestionBO> selectByIds(TenantId tenantId, List<Long> ids);

    /**
     * 管理端分页列出题目，按主键倒序，不按 status 过滤，禁用题目也在内。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param pageNum 页码，从 1 开始。
     * @param pageSize 每页条数。
     * @return 当页题目列表与符合条件的总条数。
     */
    PageData<QuestionBO> selectPage(TenantId tenantId, int pageNum, int pageSize);

    /**
     * 按学科列出题目；grade 为 null 时不限年级，非空时须同时匹配年级。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param subjectCode 学科编码。
     * @param grade 年级，可为 null 表示不限。
     * @return 题目列表；无匹配时返回空列表。
     */
    List<QuestionBO> selectBySubjectAndGrade(TenantId tenantId, String subjectCode, Integer grade);

    /**
     * 按难度档位列出题目，不限学科与年级。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param difficulty 难度档位，1 基础、2 中等、3 困难、4 竞赛。
     * @return 题目列表；该档位无题时返回空列表。
     */
    List<QuestionBO> selectByDifficulty(TenantId tenantId, Integer difficulty);

    /**
     * 按题型列出题目，以题型编码匹配；type 不能为 null。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param type 题型。
     * @return 题目列表；该题型无题时返回空列表。
     */
    List<QuestionBO> selectByType(TenantId tenantId, QuestionType type);

    /**
     * 按题目编号（业务编码）查题。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param code 题目编号。
     * @return 命中的题目；该租户下不存在时返回 null。
     */
    QuestionBO selectByCode(TenantId tenantId, String code);

    /**
     * 把题目的累计使用次数加一，原值为空时按 0 计。题目不存在或不属于该租户时抛 IllegalStateException。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 被选用的题目主键。
     */
    void incrementUsedCount(TenantId tenantId, Long id);

    /**
     * 列出该租户的全部题目，无排序约定。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @return 题目列表；题库为空时返回空列表。
     */
    List<QuestionBO> selectAll(TenantId tenantId);

    /**
     * 新增一条题目记录，租户以 tenantId 为准写入。
     * 新增时删除标志置为未删除。成功后把数据库生成的主键回填到 entity.id；影响 0 行时抛 IllegalStateException。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待新增的题目，主键无需预填。
     * @return 影响行数，正常为 1。
     */
    int insert(TenantId tenantId, QuestionBO entity);

    /**
     * 按租户与 entity.id 定位并更新题目字段。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param entity 待更新的题目，id 必须指向已有记录。
     * @return 影响行数，正常为 1。
     */
    int update(TenantId tenantId, QuestionBO entity);

    /**
     * 删除该租户下 id 对应的题目。记录不存在或不属于该租户时影响 0 行并抛 IllegalStateException。
     *
     * @param tenantId 题目所属租户，读写均限定在此租户内，跨租户记录视为不存在。
     * @param id 待删除的题目主键。
     * @return 影响行数，正常为 1。
     */
    int deleteById(TenantId tenantId, Long id);

    /**
     * 判断该租户内该题目是否已被试卷组成、错题、学习记录或复习任务引用，供删除题目前校验（知识点关联不在此列，删除时级联清理）。
     *
     * @param tenantId 题目所属租户，只统计该租户内的引用。
     * @param id 题目主键。
     * @return 任一引用表存在该题目时为 true。
     */
    boolean existsReferences(TenantId tenantId, Long id);

    /**
     * 删除该租户内该题目的全部题目-知识点关联，供删除题目时级联清理；本无关联时静默无操作。
     *
     * @param tenantId 题目所属租户，只删除该租户内的关联。
     * @param id 题目主键。
     */
    void deleteKnowledgeLinksByQuestionId(TenantId tenantId, Long id);
}
